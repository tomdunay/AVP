package com.avp.tv.ui.iptv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import androidx.tv.material3.MaterialTheme
import com.avp.tv.R
import com.avp.tv.data.iptv.ChannelLogoCache
import com.avp.tv.data.iptv.IptvCountryGroup
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.i18n.str
import com.avp.tv.player.HudAccent
import com.avp.tv.ui.components.*
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal val ListMuted = AvpColors.TextSecondary
internal val ListPanel = AvpColors.Surface
internal val ListLine = AvpColors.Divider
internal val ListShape = RoundedCornerShape(14.dp)

internal fun channelCount(size: Int) = if (size == 1) str(R.string.channel_list_single)
    else str(R.string.channel_list_count, size)

@Composable
internal fun ChannelListDialog(
    state: ChannelLists,
    channel: NetworkFileItem?,
    update: ((ChannelLists) -> ChannelLists) -> Unit,
    switching: Boolean = false,
    groups: List<IptvCountryGroup> = emptyList(),
    onDismiss: () -> Unit
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var choice by rememberSaveable { mutableStateOf(state.active) }
    val name = choice?.takeIf { it in state.lists } ?: state.lists.keys.firstOrNull()
    if (channel != null || switching) {
        ListPicker(state, channel, update, { creating = true }, onDismiss)
    } else {
        // Older saved lists lack logo metadata. Resolve only their entries from the loaded guide.
        val logos by produceState(emptyMap<String, String>(), groups, name, state.lists[name]) {
            val channels = state.lists[name].orEmpty()
            value = withContext(Dispatchers.Default) {
                val needed = channels.filter { it.channelLogoUrl.isEmpty() }.mapTo(hashSetOf()) { it.fullUri }
                if (needed.isEmpty()) emptyMap() else groups.asSequence().flatMap { it.channels }
                    .filter { it.streamUrl in needed && it.logoUrl.isNotBlank() }
                    .associate { it.streamUrl to it.logoUrl }
            }
        }
        ChannelListManager(state, name, logos, update, { choice = it }, { creating = true }, { renaming = it }, onDismiss)
    }
    if (creating || renaming != null) ListNameDialog(state, channel, update, renaming, close = {
        creating = false
        renaming = null
    }) { choice = it }
}

@Composable
internal fun ListTile(
    modifier: Modifier = Modifier,
    marked: Boolean = false,
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val fill by animateColorAsState(when {
        focused -> AvpColors.SurfaceFocused
        marked -> AvpColors.SurfaceElevated
        else -> Color.White.copy(alpha = .045f)
    }, tween(130), label = "List focus")
    Row(modifier.clip(ListShape).background(fill)
        .border(if (focused) 2.dp else 1.dp, when {
            focused -> HudAccent
            marked -> HudAccent.copy(alpha = .34f)
            else -> ListLine
        }, ListShape)
        .clickable(interactionSource = source, indication = null, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content)
}

private val markColors = listOf(Color(0xFF326D71), Color(0xFF535B94), Color(0xFF375D84), Color(0xFF81516B))

@Composable
internal fun ChannelMark(item: NetworkFileItem, fallback: String? = null) {
    val url = item.channelLogoUrl.ifBlank { fallback.orEmpty() }
    val context = LocalContext.current
    var logo by remember(url) { mutableStateOf(ChannelLogoCache.getFromMemory(url)) }
    LaunchedEffect(url) {
        if (url.isNotBlank() && logo == null) {
            delay(85)
            logo = ChannelLogoCache.load(context, url)
        }
    }
    val shade = markColors[Math.floorMod(item.name.hashCode(), markColors.size)]
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(11.dp))
        .background(Brush.linearGradient(listOf(if (logo == null) shade else ListPanel, AvpColors.Background)))
        .border(1.dp, ListLine, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
        val bitmap = logo
        if (bitmap == null) Text(item.name.trim().take(2).uppercase(), color = Color.White,
            fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        else Image(bitmap, null, modifier = Modifier.fillMaxSize().padding(4.dp))
    }
}

@Composable
private fun ListPicker(
    state: ChannelLists, channel: NetworkFileItem?, update: ((ChannelLists) -> ChannelLists) -> Unit,
    create: () -> Unit, dismiss: () -> Unit
) {
    val switching = channel == null
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(.42f))))
            .padding(16.dp), contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.matchParentSize().pointerInput(dismiss) { detectTapGestures { dismiss() } })
            Column(Modifier.widthIn(max = 398.dp).fillMaxWidth().heightIn(max = 620.dp)
                .clip(RoundedCornerShape(24.dp)).background(Color(0xF0121824))
                .border(1.dp, ListLine, RoundedCornerShape(24.dp))
                .pointerInput(Unit) { detectTapGestures { } }.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (channel != null) ChannelMark(channel)
                    else Icon(Icons.Rounded.List, null, tint = HudAccent, modifier = Modifier.size(30.dp))
                    Column(Modifier.weight(1f)) {
                        Text(str(if (switching) R.string.channel_list_switch else R.string.channel_list_membership),
                            fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        if (channel != null) Text(channel.name, color = HudAccent, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                    }
                }
                Text(str(if (switching) R.string.channel_list_choose_hint else R.string.channel_list_add_hint),
                    color = ListMuted, fontSize = 13.sp, lineHeight = 17.sp)
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (switching) item {
                        ListTile(Modifier.fillMaxWidth().focusRequester(first), state.active == null, {
                            state.active?.let { active -> update { it.toggle(active) } }
                            dismiss()
                        }) {
                            Icon(Icons.Rounded.LiveTv, null, tint = HudAccent)
                            Text(str(R.string.channel_list_all), Modifier.weight(1f), color = Color.White)
                            if (state.active == null) Icon(Icons.Rounded.Check, null, tint = HudAccent)
                        }
                    }
                    items(state.lists.keys.toList(), key = { it }) { name ->
                        val entries = state.lists.getValue(name)
                        val checked = if (channel == null) name == state.active
                            else entries.any { it.fullUri == channel.fullUri }
                        val focus = if (!switching && name == state.lists.keys.first()) Modifier.focusRequester(first) else Modifier
                        ListTile(Modifier.fillMaxWidth().then(focus).semantics { selected = checked }, checked, {
                            if (channel != null) update { it.toggleMembership(name, channel) }
                            else if (entries.isNotEmpty()) {
                                if (!checked) update { it.toggle(name) }
                                dismiss()
                            }
                        }) {
                            Icon(when {
                                checked -> Icons.Rounded.CheckCircle
                                switching -> Icons.Rounded.RadioButtonUnchecked
                                else -> Icons.Rounded.CheckBoxOutlineBlank
                            }, null, tint = if (checked) HudAccent else ListMuted)
                            Text(name, Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (entries.isEmpty()) str(R.string.channel_list_empty_label) else entries.size.toString(),
                                color = if (checked) HudAccent else ListMuted, fontSize = 14.sp)
                        }
                    }
                    if (!switching) item {
                        ListTile(Modifier.fillMaxWidth().then(if (state.lists.isEmpty()) Modifier.focusRequester(first)
                            else Modifier), onClick = create) {
                            Icon(Icons.Rounded.Add, null, tint = HudAccent)
                            Text(str(R.string.channel_list_new), color = HudAccent)
                        }
                    }
                }
                ListTile(Modifier.fillMaxWidth(), onClick = dismiss) {
                    Spacer(Modifier.weight(1f))
                    Text(str(if (switching) R.string.action_close else R.string.channel_list_done),
                        color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                }
            }
        }
        LaunchedEffect(Unit) { first.requestFocus() }
    }
}

@Composable
private fun ListNameDialog(
    state: ChannelLists, channel: NetworkFileItem?, update: ((ChannelLists) -> ChannelLists) -> Unit,
    original: String?, close: () -> Unit, onSaved: (String) -> Unit
) {
    var input by rememberSaveable(original) { mutableStateOf(original.orEmpty()) }
    val focus = remember { FocusRequester() }
    val key = input.trim()
    val duplicate = state.lists.keys.any { it != original && it.equals(key, true) }
    AvpDialogContainer(onDismiss = { close() }) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(str(if (original == null) R.string.channel_list_new else R.string.channel_list_rename), style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary)
            AvpTextField(input, { input = it.take(48) }, str(R.string.channel_list_name),
                modifier = Modifier.fillMaxWidth().focusRequester(focus))
            if (duplicate) Text(str(R.string.channel_list_duplicate), color = AvpColors.Danger)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AvpDialogButton(str(R.string.action_cancel)) { close() }
                if (key.isNotEmpty() && key != original && !duplicate) {
                    AvpDialogButton(str(if (original == null) R.string.channel_list_create else R.string.action_rename), primary = true) {
                        update { lists ->
                            when {
                                original != null -> lists.rename(original, key)
                                channel != null -> lists.create(key).add(key, channel)
                                else -> lists.create(key)
                            }
                        }
                        close()
                        onSaved(key)
                    }
                }
            }
        }
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}
