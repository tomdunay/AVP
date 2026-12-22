package com.avp.tv.ui.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*
import com.avp.tv.R
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.*
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface
import kotlinx.coroutines.launch

@Composable
internal fun ChannelListDialog(
    state: ChannelLists,
    channel: NetworkFileItem?,
    update: ((ChannelLists) -> ChannelLists) -> Unit,
    onDismiss: () -> Unit
) {
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val name = editing
    val items = state.lists[name]

    if (creating) {
        var input by remember { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        val key = input.trim()
        val duplicate = state.lists.keys.any { it.equals(key, true) }
        AvpDialogContainer(onDismiss = { creating = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(str(R.string.channel_list_new), style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary)
                AvpTextField(input, { input = it.take(48) }, str(R.string.channel_list_name),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus))
                if (duplicate) Text(str(R.string.channel_list_duplicate), color = AvpColors.Danger)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AvpDialogButton(str(R.string.action_cancel)) { creating = false }
                    if (key.isNotEmpty() && !duplicate) {
                        AvpDialogButton(str(R.string.channel_list_create), primary = true) {
                            update { lists ->
                                val created = lists.create(key)
                                if (channel == null) created else created.add(key, channel)
                            }
                            creating = false
                            if (channel != null) onDismiss()
                        }
                    }
                }
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        }
    } else if (name != null && items != null) {
        if (deleting) {
            AvpConfirmDialog(str(R.string.channel_list_delete), str(R.string.channel_list_delete_prompt, name),
                onDismiss = { deleting = false }, onConfirm = {
                    update { it.delete(name) }
                    deleting = false
                    editing = null
                })
        } else {
            ListEditor(name, items, state.active == name, update,
                onDelete = { deleting = true }, onBack = { editing = null })
        }
    } else {
        AvpContextDialog(
            title = if (channel == null) str(R.string.channel_lists) else str(R.string.add_to_list) + " · " + channel.name,
            scrollActions = true, width = 490.dp, onDismiss = onDismiss
        ) { focus ->
            if (channel == null) Text(str(R.string.channel_list_hint), color = AvpColors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium)
            state.lists.entries.forEachIndexed { i, (list, channels) ->
                val added = channel != null && channels.any { it.fullUri == channel.fullUri }
                val active = state.active == list
                val label = buildString {
                    append(list).append("  ·  ").append(channels.size)
                    if (active) append("  ·  ").append(str(R.string.channel_list_active))
                    if (added) append("  ·  ").append(str(R.string.channel_list_added))
                }
                AvpDialogActionRow(
                    when {
                        added -> Icons.Rounded.CheckCircle
                        active -> Icons.Rounded.PlayArrow
                        else -> Icons.Rounded.LiveTv
                    },
                    label, tint = if (active || added) AvpColors.Secondary else null,
                    modifier = if (i == 0) Modifier.focusRequester(focus) else Modifier
                ) {
                    if (channel == null) editing = list
                    else {
                        if (!added) update { it.add(list, channel) }
                        onDismiss()
                    }
                }
            }
            AvpDialogActionRow(Icons.Rounded.Add, str(R.string.channel_list_new),
                modifier = if (state.lists.isEmpty()) Modifier.focusRequester(focus) else Modifier
            ) { creating = true }
        }
    }
}

@Composable
private fun ListEditor(
    name: String,
    channels: List<NetworkFileItem>,
    active: Boolean,
    update: ((ChannelLists) -> ChannelLists) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit
) {
    val focus = remember { FocusRequester() }
    val row = rememberLazyListState()
    val scope = rememberCoroutineScope()
    AvpDialogContainer(width = 650.dp, onDismiss = onBack, padding = 18.dp) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(name, style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                AvpDialogButton(str(R.string.cd_back), modifier = Modifier.focusRequester(focus), onClick = onBack)
                if (channels.isNotEmpty()) {
                    AvpDialogButton(str(if (active) R.string.channel_list_disable else R.string.channel_list_enable),
                        primary = !active) { update { it.toggle(name) } }
                }
                AvpDialogButton(str(R.string.channel_list_delete), danger = true, onClick = onDelete)
            }
            if (channels.isEmpty()) {
                Text(str(R.string.channel_list_empty), color = AvpColors.TextSecondary)
            } else {
                LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(4.dp)) {
                    itemsIndexed(channels, key = { _, item -> item.fullUri }) { index, item ->
                        fun move(delta: Int) {
                            update { it.move(name, item.fullUri, delta) }
                            scope.launch { row.animateScrollToItem(index + delta) }
                        }
                        Column(Modifier.width(196.dp).background(AvpColors.Surface, RoundedCornerShape(14.dp)).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${index + 1} / ${channels.size}", color = AvpColors.Secondary,
                                style = MaterialTheme.typography.labelMedium)
                            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = AvpColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                EditorAction(Icons.Rounded.ChevronLeft, str(R.string.channel_list_left), index > 0) { move(-1) }
                                EditorAction(Icons.Rounded.ChevronRight, str(R.string.channel_list_right), index < channels.lastIndex) { move(1) }
                                EditorAction(Icons.Rounded.Delete, str(R.string.action_remove), danger = true) {
                                    focus.requestFocus()
                                    update { it.remove(name, item.fullUri) }
                                }
                            }
                        }
                    }
                }
            }
        }
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun EditorAction(icon: ImageVector, label: String, enabled: Boolean = true,
                         danger: Boolean = false, action: () -> Unit) {
    Surface(onClick = action, enabled = enabled, modifier = Modifier.size(48.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = AvpColors.SurfaceElevated,
            contentColor = if (danger) AvpColors.Danger else AvpColors.TextPrimary,
            focusedContentColor = AvpColors.TextPrimary,
            focusedContainerColor = if (danger) AvpColors.Danger else AvpColors.Primary)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, label)
        }
    }
}
