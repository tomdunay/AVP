package com.avp.tv.ui.recent

import com.avp.tv.data.model.cleanTitle
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import com.avp.tv.R
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpConfirmDialog
import com.avp.tv.ui.components.AvpContextDialog
import com.avp.tv.ui.components.AvpDialogActionRow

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
    AvpContextDialog(title = cleanTitle(entry.title), onDismiss = onDismiss) { firstFocus ->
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
