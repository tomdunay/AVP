package com.avp.tv.ui.recent

import com.avp.tv.data.model.cleanTitle
import com.avp.tv.ui.theme.LocalModernUi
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LiveTv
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpConfirmDialog
import com.avp.tv.ui.components.AvpContextDialog
import com.avp.tv.ui.components.AvpDialogActionRow
import com.avp.tv.ui.components.AvpEmptyStateCard
import com.avp.tv.ui.components.AvpTextPill
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface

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
    var showClearConfirm by remember { mutableStateOf(false) }
    val removeFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var pendingFocusAfterRemove by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(history, pendingFocusAfterRemove) {
        val activeUris = history.mapTo(HashSet(history.size)) { it.uri }
        removeFocusRequesters.keys.retainAll(activeUris)
        val (deletedUri, nextUri) = pendingFocusAfterRemove ?: return@LaunchedEffect
        if (deletedUri !in activeUris) {
            if (nextUri in activeUris) {
                removeFocusRequesters[nextUri]?.let { runCatching { it.requestFocus() } }
            }
            pendingFocusAfterRemove = null
        }
    }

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
                AvpTextPill(
                    icon = Icons.Rounded.DeleteSweep,
                    label = str(R.string.clear_history),
                    focusedContainerColor = AvpColors.Danger,
                    onClick = { showClearConfirm = true }
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        if (history.isEmpty()) {
            AvpEmptyStateCard(
                icon = Icons.Rounded.History,
                iconTint = AvpColors.Primary.copy(alpha = 0.7f),
                title = str(R.string.no_recent_videos),
                subtitle = str(R.string.no_recent_videos_hint)
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 36.dp)
            ) {
                itemsIndexed(history, key = { _, it -> it.uri }) { index, entry ->
                    val removeFocusRequester = remember(entry.uri) {
                        removeFocusRequesters.getOrPut(entry.uri) { FocusRequester() }
                    }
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
                                            imageVector = when {
                                                entry.completed -> Icons.Rounded.CheckCircle
                                                entry.durationMs <= 0L -> Icons.Rounded.LiveTv
                                                else -> Icons.Rounded.PlayArrow
                                            },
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
                                        val statusText = when {
                                            entry.completed -> str(R.string.completed_play_again)
                                            entry.durationMs <= 0L -> {
                                                val group = entry.parentPath.takeIf { it.isNotBlank() && !it.contains("://") }
                                                if (group != null) "${str(R.string.badge_live)} · $group" else str(R.string.badge_live)
                                            }
                                            else -> "${FileFormatUtils.formatDuration(entry.positionMs)} / ${FileFormatUtils.formatDuration(entry.durationMs)}"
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

                        if (entry.canOpenFolder) {
                            Surface(
                                onClick = { onOpenFolder(entry) },
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = AvpColors.Surface,
                                    focusedContainerColor = AvpColors.Primary,
                                    contentColor = AvpColors.TextSecondary,
                                    focusedContentColor = Color.White
                                ),
                                modifier = Modifier.size(width = 48.dp, height = 68.dp)
                            ) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.FolderOpen, str(R.string.open_folder), Modifier.size(22.dp))
                                }
                            }
                        }

                        Surface(
                            onClick = {
                                val nextTarget = history.getOrNull(index + 1) ?: history.getOrNull(index - 1)
                                if (nextTarget != null) {
                                    pendingFocusAfterRemove = entry.uri to nextTarget.uri
                                    removeFocusRequesters[nextTarget.uri]?.let { runCatching { it.requestFocus() } }
                                }
                                onRemoveItem(entry)
                            },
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
                            modifier = Modifier
                                .size(width = 48.dp, height = 68.dp)
                                .focusRequester(removeFocusRequester)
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

    HistoryActions(contextEntry, { contextEntry = null }, onOpenFolder, onRemoveItem, onDeleteItem)

    if (showClearConfirm) {
        AvpConfirmDialog(
            title = str(R.string.clear_history_confirm_title),
            message = str(R.string.clear_history_confirm_message),
            confirmLabel = str(R.string.clear_watch_history),
            icon = Icons.Rounded.DeleteSweep,
            onDismiss = { showClearConfirm = false },
            onConfirm = {
                showClearConfirm = false
                onClearHistory()
            }
        )
    }
}

private val WatchHistoryEntity.isStream: Boolean
    get() = serverId <= 0L && FileFormatUtils.isStreamUri(uri)

private val WatchHistoryEntity.canOpenFolder: Boolean
    get() = !isStream || parentPath.isNotBlank()

@Composable
internal fun HistoryActions(
    contextEntry: WatchHistoryEntity?,
    onDismiss: () -> Unit,
    onOpenFolder: (WatchHistoryEntity) -> Unit,
    onRemoveItem: (WatchHistoryEntity) -> Unit,
    onDeleteItem: (WatchHistoryEntity) -> Unit
) {
    var pendingDeleteEntry by remember { mutableStateOf<WatchHistoryEntity?>(null) }
    contextEntry?.let { entry ->
        HistoryContextDialog(
            entry = entry,
            onDismiss = { onDismiss() },
            onOpenFolder = {
                onDismiss()
                onOpenFolder(entry)
            },
            onRemoveFromContinue = {
                onDismiss()
                onRemoveItem(entry)
            },
            onRequestDelete = {
                onDismiss()
                pendingDeleteEntry = entry
            }
        )
    }

    pendingDeleteEntry?.let { entry ->
        AvpConfirmDialog(
            title = str(R.string.delete_file_q),
            message = str(R.string.delete_file_confirm, entry.title),
            onDismiss = { pendingDeleteEntry = null },
            onConfirm = {
                pendingDeleteEntry = null
                onDeleteItem(entry)
            }
        )
    }
}

@Composable
private fun HistoryContextDialog(
    entry: WatchHistoryEntity,
    onDismiss: () -> Unit,
    onOpenFolder: () -> Unit,
    onRemoveFromContinue: () -> Unit,
    onRequestDelete: () -> Unit
) {
    AvpContextDialog(title = if (LocalModernUi.current) cleanTitle(entry.title) else entry.title, onDismiss = onDismiss) { firstFocus ->
        val canOpenFolder = entry.canOpenFolder
        if (canOpenFolder) {
            AvpDialogActionRow(
                icon = Icons.Rounded.FolderOpen,
                label = str(R.string.open_folder),
                modifier = Modifier.focusRequester(firstFocus),
                onClick = onOpenFolder
            )
        }

        AvpDialogActionRow(
            icon = Icons.Rounded.Close,
            label = str(R.string.remove_from_continue),
            modifier = if (!canOpenFolder) Modifier.focusRequester(firstFocus) else Modifier,
            onClick = onRemoveFromContinue
        )

        if (!entry.isStream) {
            AvpDialogActionRow(
                icon = Icons.Rounded.DeleteForever,
                label = str(R.string.delete_file),
                danger = true,
                onClick = onRequestDelete
            )
        }
    }
}
