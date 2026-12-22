package com.avp.tv.ui.iptv

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.avp.tv.R
import com.avp.tv.i18n.str
import com.avp.tv.player.HudAccent
import com.avp.tv.ui.components.AvpConfirmDialog

@Composable
internal fun ChannelListManager(
    state: ChannelLists, name: String?, logos: Map<String, String>,
    update: ((ChannelLists) -> ChannelLists) -> Unit,
    select: (String) -> Unit, create: () -> Unit, rename: (String) -> Unit, dismiss: () -> Unit
) {
    var deleting by remember { mutableStateOf(false) }
    var moving by remember(name) { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val names = state.lists.keys.toList()
    val selectedIndex = names.indexOf(name).coerceAtLeast(0)
    val menu = rememberLazyListState(selectedIndex)
    val active = name != null && name == state.active
    val channels = state.lists[name].orEmpty()
    val tv = LocalContext.current.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
    Dialog(onDismissRequest = { if (moving) moving = false else dismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Brush.linearGradient(
            listOf(Color(0xFF102C33), Color(0xFF0B1522), Color(0xFF080F1A)))).safeDrawingPadding()) {
            val small = maxWidth < 440.dp
            val compact = maxWidth < 650.dp
            val tight = maxHeight < 420.dp
            val inset = if (compact || tight) 12.dp else 24.dp
            val sideWidth = (maxWidth * .27f).coerceIn(188.dp, 336.dp)
            val listItem: @Composable (String) -> Unit = { key ->
                val playing = state.active == key
                val chosen = key == name
                ListTile((if (compact) Modifier.width(205.dp) else Modifier.fillMaxWidth())
                    .then(if (chosen) Modifier.focusRequester(first) else Modifier)
                    .semantics { selected = chosen }, chosen, { moving = false; select(key) }) {
                    if (playing) Box(Modifier.size(9.dp).background(HudAccent, CircleShape))
                    else Icon(Icons.Rounded.List, null, tint = ListMuted, modifier = Modifier.size(17.dp))
                    Text(key, Modifier.weight(1f), color = Color.White, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(state.lists.getValue(key).size.toString(), color = if (playing) HudAccent else ListMuted,
                        modifier = Modifier.background(Color.Black.copy(.22f), CircleShape)
                            .padding(horizontal = 9.dp, vertical = 3.dp), fontSize = 13.sp)
                }
            }
            Column(Modifier.fillMaxSize().padding(horizontal = inset, vertical = if (tight) 6.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (tight) 6.dp else 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ListTile(onClick = dismiss) { Icon(Icons.Rounded.Close, str(R.string.action_close), tint = Color.White) }
                    Text(str(R.string.channel_lists), Modifier.weight(1f), color = Color.White,
                        fontSize = if (compact) 21.sp else 27.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ListTile(if (name == null) Modifier.focusRequester(first) else Modifier, marked = true, onClick = create) {
                        Icon(Icons.Rounded.Add, str(R.string.channel_list_new).takeIf { small }, tint = HudAccent)
                        if (!small) Text(str(R.string.channel_list_new), color = HudAccent, fontWeight = FontWeight.Bold)
                    }
                }
                if (name == null) {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Icon(Icons.Rounded.PlaylistAdd, null, Modifier.size(60.dp), tint = HudAccent)
                        Text(str(R.string.channel_list_first), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(str(R.string.channel_list_hint), color = ListMuted,
                            modifier = Modifier.padding(12.dp).widthIn(max = 430.dp))
                    }
                } else {
                    if (compact) LazyRow(state = menu, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(names, key = { it }) { listItem(it) }
                    }
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        if (!compact) Column(Modifier.width(sideWidth).fillMaxHeight()
                            .background(Color.Black.copy(.18f), RoundedCornerShape(20.dp)).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(str(R.string.channel_list_select).uppercase(), color = ListMuted, fontSize = 12.sp,
                                letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold)
                            LazyColumn(state = menu, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(names, key = { it }) { listItem(it) }
                            }
                        }
                        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (!tight) Text(channelCount(channels.size), color = ListMuted, fontSize = 13.sp)
                                }
                                if (channels.isNotEmpty()) ListTile(marked = active, onClick = { update { it.toggle(name) } }) {
                                    Icon(if (active) Icons.Rounded.CheckCircle else Icons.Rounded.PlayArrow,
                                        if (small) str(if (active) R.string.channel_list_disable else R.string.channel_list_enable)
                                        else if (active) str(R.string.channel_list_active) else null,
                                        tint = HudAccent, modifier = Modifier.size(19.dp))
                                    if (!small) Text(str(if (active) R.string.channel_list_disable else R.string.channel_list_enable),
                                        color = if (active) HudAccent else Color.White, fontSize = 14.sp)
                                }
                                ListTile(onClick = { rename(name) }) {
                                    Icon(Icons.Rounded.Edit, str(R.string.channel_list_rename), tint = HudAccent)
                                }
                                ListTile(onClick = { deleting = true }) {
                                    Icon(Icons.Rounded.DeleteOutline, str(R.string.channel_list_delete), tint = Color(0xFFFFA9A9))
                                }
                            }
                            if (channels.isEmpty()) {
                                Text(str(R.string.channel_list_empty), color = ListMuted,
                                    modifier = Modifier.fillMaxWidth().background(ListPanel, ListShape).padding(20.dp))
                            } else key(name) {
                                if (!tight || moving) Text(str(when {
                                    moving -> R.string.channel_list_drop
                                    tv -> R.string.channel_list_remote
                                    else -> R.string.channel_list_drag
                                }), color = if (moving) HudAccent else ListMuted, fontSize = 13.sp)
                                ChannelOrder(channels, logos, moving, { moving = it },
                                    move = { uri, delta -> update { it.move(name, uri, delta) } },
                                    remove = { uri -> update { it.remove(name, uri) } })
                            }
                        }
                    }
                }
            }
            LaunchedEffect(name, compact) {
                if (name != null && menu.layoutInfo.visibleItemsInfo.none { it.index == selectedIndex }) {
                    menu.scrollToItem(selectedIndex)
                }
                withFrameNanos { }
                first.requestFocus()
            }
        }
        if (deleting && name != null) AvpConfirmDialog(
            str(R.string.channel_list_delete), str(R.string.channel_list_delete_prompt, name),
            onDismiss = { deleting = false },
            onConfirm = { update { it.delete(name) }; deleting = false })
    }
}
