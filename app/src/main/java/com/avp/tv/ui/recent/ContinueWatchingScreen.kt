package com.avp.tv.ui.recent

import com.avp.tv.i18n.str
import com.avp.tv.R
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.avp.tv.ui.theme.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.ui.theme.AvpColors

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ContinueWatchingScreen(
    history: List<WatchHistoryEntity>,
    onResume: (WatchHistoryEntity) -> Unit,
    onOpenFolder: (WatchHistoryEntity) -> Unit,
    onRemoveItem: (WatchHistoryEntity) -> Unit,
    onDeleteItem: (WatchHistoryEntity) -> Unit,
    onClearHistory: () -> Unit
) {
    var contextEntry by remember { mutableStateOf<WatchHistoryEntity?>(null) }
    var pendingDeleteEntry by remember { mutableStateOf<WatchHistoryEntity?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(horizontal = 32.dp, vertical = 24.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = str(R.string.continue_watching),
                    style = MaterialTheme.typography.displaySmall,
                    color = AvpColors.TextPrimary
                )
                Text(
                    text = str(R.string.continue_watching_sub),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AvpColors.TextSecondary
                )
            }

            if (history.isNotEmpty()) {
                Surface(
                    onClick = onClearHistory,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.SurfaceElevated,
                        focusedContainerColor = AvpColors.Danger,
                        contentColor = AvpColors.TextPrimary,
                        focusedContentColor = Color.White
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(str(R.string.clear_history), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        if (history.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(AvpColors.Surface)
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = AvpColors.Primary.copy(alpha = 0.7f),
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(str(R.string.no_recent_videos), style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        str(R.string.no_recent_videos_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AvpColors.TextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 36.dp)
            ) {
                items(history, key = { it.uri }) { entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            onClick = { onResume(entry) },
                            onLongClick = { contextEntry = entry },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = AvpColors.Surface.copy(alpha = 0.88f),
                                focusedContainerColor = AvpColors.SurfaceFocused,
                                contentColor = AvpColors.TextPrimary
                            ),
                            border = ClickableSurfaceDefaults.border(
                                focusedBorder = Border(BorderStroke(2.dp, AvpColors.PrimaryGlow))
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(AvpColors.Primary.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (entry.completed) Icons.Rounded.CheckCircle else Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = if (entry.completed) AvpColors.Secondary else AvpColors.Primary,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val statusText = if (entry.completed) {
                                            str(R.string.completed_play_again)
                                        } else {
                                            "${FileFormatUtils.formatDuration(entry.positionMs)} / ${FileFormatUtils.formatDuration(entry.durationMs)}"
                                        }
                                        Text(
                                            text = statusText,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (entry.completed) AvpColors.Secondary else AvpColors.TextSecondary
                                        )
                                    }
                                }
                                if (!entry.completed && entry.progressFraction > 0.01f) {
                                    LinearProgressIndicator(
                                        progress = { entry.progressFraction },
                                        modifier = Modifier.fillMaxWidth().height(3.dp),
                                        color = AvpColors.Primary,
                                        trackColor = AvpColors.Divider
                                    )
                                }
                            }
                        }

                        Surface(
                            onClick = { onRemoveItem(entry) },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = AvpColors.Surface.copy(alpha = 0.88f),
                                focusedContainerColor = AvpColors.Danger,
                                contentColor = AvpColors.TextSecondary,
                                focusedContentColor = Color.White
                            ),
                            border = ClickableSurfaceDefaults.border(
                                focusedBorder = Border(BorderStroke(2.dp, Color.White.copy(alpha = 0.7f)))
                            ),
                            modifier = Modifier.size(width = 48.dp, height = 68.dp)
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = str(R.string.remove_from_continue),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    contextEntry?.let { entry ->
        HistoryContextDialog(
            entry = entry,
            onDismiss = { contextEntry = null },
            onOpenFolder = {
                contextEntry = null
                onOpenFolder(entry)
            },
            onRemoveFromContinue = {
                contextEntry = null
                onRemoveItem(entry)
            },
            onRequestDelete = {
                contextEntry = null
                pendingDeleteEntry = entry
            }
        )
    }

    pendingDeleteEntry?.let { entry ->
        DeleteHistoryItemConfirmDialog(
            entry = entry,
            onDismiss = { pendingDeleteEntry = null },
            onConfirmDelete = {
                pendingDeleteEntry = null
                onDeleteItem(entry)
            }
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HistoryContextDialog(
    entry: WatchHistoryEntity,
    onDismiss: () -> Unit,
    onOpenFolder: () -> Unit,
    onRemoveFromContinue: () -> Unit,
    onRequestDelete: () -> Unit
) {
    var hasSeenFreshKeyDown by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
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
                                    return@onPreviewKeyEvent true
                                }
                            }
                            android.view.KeyEvent.ACTION_UP -> {
                                if (!hasSeenFreshKeyDown) {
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
                text = entry.title,
                style = MaterialTheme.typography.titleLarge,
                color = AvpColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))

            val isIptvStream = entry.serverId <= 0L && (
                entry.uri.startsWith("http://", ignoreCase = true) ||
                    entry.uri.startsWith("https://", ignoreCase = true) ||
                    entry.uri.startsWith("rtsp://", ignoreCase = true) ||
                    entry.uri.startsWith("rtmp://", ignoreCase = true)
                )
            val canOpenFolder = !isIptvStream || entry.parentPath.isNotBlank()

            if (canOpenFolder) {
                HistoryDialogRow(
                    icon = Icons.Rounded.FolderOpen,
                    label = str(R.string.open_folder),
                    modifier = Modifier.focusRequester(firstFocus),
                    onClick = onOpenFolder
                )
            }

            HistoryDialogRow(
                icon = Icons.Rounded.Close,
                label = str(R.string.remove_from_continue),
                modifier = if (!canOpenFolder) Modifier.focusRequester(firstFocus) else Modifier,
                onClick = onRemoveFromContinue
            )

            if (!isIptvStream) {
                HistoryDialogRow(
                    icon = Icons.Rounded.DeleteForever,
                    label = str(R.string.delete_file),
                    danger = true,
                    onClick = onRequestDelete
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DeleteHistoryItemConfirmDialog(
    entry: WatchHistoryEntity,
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
                Text(str(R.string.delete_file_q), style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)
            }
            Text(
                text = str(R.string.delete_file_confirm, entry.title),
                style = MaterialTheme.typography.bodyLarge,
                color = AvpColors.TextSecondary
            )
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
                        Text(str(R.string.action_cancel), style = MaterialTheme.typography.titleMedium)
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
                        Text(str(R.string.yes_delete), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HistoryDialogRow(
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
