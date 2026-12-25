package com.avp.tv.ui.modern

import com.avp.tv.ui.HomeData
import com.avp.tv.ui.theme.LocalKeepFocus
import com.avp.tv.data.db.isChannel
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.*
import com.avp.tv.R
import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.db.isCountry
import com.avp.tv.data.iptv.IptvSource
import com.avp.tv.data.model.DiscoveredDevice
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.model.cleanTitle
import com.avp.tv.i18n.str
import com.avp.tv.ui.LiveTab
import com.avp.tv.ui.MainViewModel
import com.avp.tv.ui.NavSection
import com.avp.tv.ui.components.*
import com.avp.tv.ui.favorites.RenameFavoriteDialog
import com.avp.tv.ui.network.AddEditServerDialog
import com.avp.tv.ui.network.DirectUrlDialog
import com.avp.tv.ui.recent.HistoryActions
import com.avp.tv.ui.theme.AvpColors

private fun timeLeft(entry: WatchHistoryEntity): String {
    val minutes = ((entry.durationMs - entry.positionMs) / 60_000L).coerceAtLeast(1L).toInt()
    return if (minutes >= 60) str(R.string.time_left_hours, minutes / 60, minutes % 60) else str(R.string.time_left_minutes, minutes)
}

@Composable
private fun channelLogos(model: MainViewModel, data: HomeData): Map<String, String> {
    LaunchedEffect(data.channels, data.recentChannels) { model.learnLogos(data) }
    return model.channelLogos.byUrl.collectAsStateWithLifecycle().value
}

private fun favoriteName(favorite: FavoriteEntity) = when {
    // Countries are stored as "France (IPTV)" or with the name of the service in front.
    favorite.isCountry && favorite.alias == "${favorite.path} (IPTV)" -> IptvSource.displayName(favorite.path)
    favorite.isDirectory -> favorite.alias
    else -> cleanTitle(favorite.alias)
}

private fun placeTile(favorite: FavoriteEntity, onHold: () -> Unit, onClick: () -> Unit) = TileItem(
    "fav:${favorite.id}",
    when {
        favorite.isCountry -> Icons.Rounded.Public
        favorite.isDirectory -> Icons.Rounded.Folder
        else -> Icons.Rounded.Movie
    },
    favoriteName(favorite), accent = AvpColors.FavoriteGold,
    picture = favorite.fullUri.takeIf { !favorite.isDirectory }, onHold = onHold, onClick = onClick
)

/** Held-OK actions for a favorite. [siblings] are the favorites on the same page, in order. */
@Composable
private fun FavoriteActions(model: MainViewModel, favorite: FavoriteEntity, siblings: List<FavoriteEntity>, onDismiss: () -> Unit) {
    var renaming by remember { mutableStateOf(false) }
    if (renaming) {
        RenameFavoriteDialog(favorite, onDismiss) { model.renameFavorite(favorite, it) }
        return
    }
    val index = siblings.indexOfFirst { it.id == favorite.id }
    AvpContextDialog(favoriteName(favorite), scrollActions = true, onDismiss = onDismiss) { first ->
        AvpDialogActionRow(Icons.Rounded.Star, str(R.string.remove_from_favorites), tint = AvpColors.FavoriteGold,
            modifier = Modifier.focusRequester(first)) { onDismiss(); model.removeFavorite(favorite.id) }
        siblings.getOrNull(index - 1)?.let { other ->
            AvpDialogActionRow(Icons.Rounded.KeyboardArrowLeft, str(R.string.move_earlier)) { model.swapFavorites(favorite.id, other.id) }
        }
        siblings.getOrNull(index + 1)?.takeIf { index >= 0 }?.let { other ->
            AvpDialogActionRow(Icons.Rounded.KeyboardArrowRight, str(R.string.move_later)) { model.swapFavorites(favorite.id, other.id) }
        }
        AvpDialogActionRow(Icons.Rounded.Edit, str(R.string.action_rename)) { renaming = true }
        if (!favorite.isDirectory && favorite.serverId <= 0L) {
            AvpDialogActionRow(Icons.Rounded.PlaylistAdd, str(R.string.add_to_list)) { onDismiss(); model.addChannelToList(favorite) }
        }
    }
}

/** Held-OK actions for a recent channel. */
@Composable
private fun RecentChannelActions(model: MainViewModel, held: WatchHistoryEntity?, saved: List<FavoriteEntity>, onDismiss: () -> Unit) {
    var clearing by remember { mutableStateOf(false) }
    if (clearing) ClearRecentDialog(model) { clearing = false }
    val channel = held ?: return
    val isSaved = saved.any { it.fullUri == channel.uri }
    AvpContextDialog(channel.title, scrollActions = true, onDismiss = onDismiss) { first ->
        AvpDialogActionRow(if (isSaved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            str(if (isSaved) R.string.remove_from_favorites else R.string.add_to_favorites), tint = AvpColors.FavoriteGold,
            modifier = Modifier.focusRequester(first)) { onDismiss(); model.toggleFavoriteChannel(channel) }
        AvpDialogActionRow(Icons.Rounded.PlaylistAdd, str(R.string.add_to_list)) { onDismiss(); model.addChannelToList(channel) }
        AvpDialogActionRow(Icons.Rounded.Close, str(R.string.remove_from_recent)) { onDismiss(); model.removeRecentChannel(channel) }
        AvpDialogActionRow(Icons.Rounded.DeleteSweep, str(R.string.clear_recent), danger = true) { onDismiss(); clearing = true }
    }
}

@Composable
private fun ClearRecentDialog(model: MainViewModel, onDismiss: () -> Unit) = AvpConfirmDialog(
    str(R.string.clear_recent_confirm), str(R.string.clear_recent_message), str(R.string.clear_recent), onDismiss = onDismiss
) { onDismiss(); model.clearRecentChannels() }

@Composable
internal fun ModernHome(model: MainViewModel) {
    val data = model.home.collectAsStateWithLifecycle().value ?: return
    val logos = channelLogos(model, data)
    var heldVideo by remember { mutableStateOf<WatchHistoryEntity?>(null) }
    var heldFavorite by remember { mutableStateOf<FavoriteEntity?>(null) }
    var heldRecent by remember { mutableStateOf<WatchHistoryEntity?>(null) }
    HistoryActions(heldVideo, { heldVideo = null }, model::openFolderFromHistory, model::removeFromHistory, model::deleteFromHistory)
    RecentChannelActions(model, heldRecent, data.channels) { heldRecent = null }
    heldFavorite?.let { held ->
        FavoriteActions(model, held, if (held.isChannel) data.channels else data.places) { heldFavorite = null }
    }

    val rows = listOf(
        TileRow(str(R.string.continue_watching), data.unfinished.mapIndexed { index, entry ->
            TileItem("video:${entry.uri}", Icons.Rounded.PlayCircleFilled, cleanTitle(entry.title), timeLeft(entry),
                AvpColors.Secondary, entry.uri, entry.progressFraction, wide = index == 0,
                onHold = { heldVideo = entry }) { model.playFromHistory(entry) }
        }),
        if (data.channels.isNotEmpty()) TileRow(str(R.string.my_channels), data.channels.map { channel ->
            TileItem("fav:${channel.id}", Icons.Rounded.LiveTv, channel.alias, channel.path, SourceColors.of(channel.path),
                stripe = SourceColors.of(channel.path), logo = logos[channel.fullUri], preview = channel.fullUri,
                onHold = { heldFavorite = channel }) { model.playFavoriteChannel(channel) }
        } + TileItem("live", Icons.Rounded.GridView, str(R.string.all_channels)) { model.openLiveTv() })
        else TileRow(str(R.string.recent_channels), data.recentChannels.take(10).map { entry ->
            TileItem("video:${entry.uri}", Icons.Rounded.LiveTv, entry.title, entry.parentPath, SourceColors.of(entry.parentPath),
                stripe = SourceColors.of(entry.parentPath), logo = logos[entry.uri], preview = entry.uri, onHold = { heldRecent = entry }) { model.playRecentChannel(entry) }
        }),
        TileRow(str(R.string.nav_favorites), data.places.map { place ->
            placeTile(place, { heldFavorite = place }) { model.openFavorite(place) }
        }),
        TileRow(str(R.string.start_here),
            // Once there are favorites, Home holds only the user's own things.
            if (data.places.isNotEmpty() && data.unfinished.isNotEmpty()) emptyList()
            else data.servers.map { server ->
                TileItem("server:${server.id}", Icons.Rounded.Dns, server.name) { model.openServer(server) }
            } + listOfNotNull(
                TileItem("add", Icons.Rounded.Add, str(R.string.add_server), str(R.string.add_server_hint)) {
                    model.focusMemory["library"] = "add"
                    model.selectSection(NavSection.NETWORK)
                }.takeIf { data.servers.isEmpty() && data.libraryShown },
                TileItem("watch", Icons.Rounded.LiveTv, str(R.string.nav_live_tv), str(R.string.live_tv_hint), AvpColors.Secondary) {
                    model.openLiveTv()
                }.takeIf { data.channels.isEmpty() && data.liveShown }
            ))
    )
    TileRows("home", rows, model.focusMemory)
}

@Composable
internal fun ModernLibrary(model: MainViewModel) {
    val data = model.home.collectAsStateWithLifecycle().value ?: return
    val found by model.discoveredDevices.collectAsStateWithLifecycle()
    val scanning by model.isScanningLan.collectAsStateWithLifecycle()
    var heldVideo by remember { mutableStateOf<WatchHistoryEntity?>(null) }
    var heldFavorite by remember { mutableStateOf<FavoriteEntity?>(null) }
    var heldServer by remember { mutableStateOf<NetworkServer?>(null) }
    var heldDevice by remember { mutableStateOf<DiscoveredDevice?>(null) }
    var editing by remember { mutableStateOf<NetworkServer?>(null) }
    var adding by remember { mutableStateOf(false) }
    var openingUrl by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<NetworkServer?>(null) }

    LaunchedEffect(Unit) { if (found.isEmpty() && !scanning) model.startLanDiscovery() }

    HistoryActions(heldVideo, { heldVideo = null }, model::openFolderFromHistory, model::removeFromHistory, model::deleteFromHistory)
    heldFavorite?.let { held -> FavoriteActions(model, held, data.places) { heldFavorite = null } }
    heldServer?.let { server ->
        AvpContextDialog(server.name, onDismiss = { heldServer = null }) { first ->
            AvpDialogActionRow(Icons.Rounded.Edit, str(R.string.action_edit), modifier = Modifier.focusRequester(first)) {
                heldServer = null; editing = server
            }
            AvpDialogActionRow(Icons.Rounded.Delete, str(R.string.action_delete), danger = true) { heldServer = null; deleting = server }
        }
    }
    fun save(device: DiscoveredDevice) {
        editing = NetworkServer(name = device.name, protocol = device.protocol, host = device.host, port = device.port)
    }
    heldDevice?.let { device ->
        AvpContextDialog(device.name, onDismiss = { heldDevice = null }) { first ->
            AvpDialogActionRow(Icons.Rounded.Add, str(R.string.save_with_credentials), modifier = Modifier.focusRequester(first)) {
                heldDevice = null; save(device)
            }
        }
    }
    if (adding || editing != null) AddEditServerDialog(editing, onDismiss = { adding = false; editing = null },
        onSave = { model.saveServer(it); adding = false; editing = null }, onTest = model::testServerConnection)
    if (openingUrl) DirectUrlDialog({ openingUrl = false }) { url, title -> openingUrl = false; model.playDirectUrl(url, title) }
    deleting?.let { server ->
        AvpConfirmDialog(str(R.string.delete_server_confirm_title), str(R.string.delete_server_confirm_message, server.name),
            str(R.string.action_delete), onDismiss = { deleting = null }) { deleting = null; model.deleteServer(server.id) }
    }

    val rows = listOf(
        TileRow(str(R.string.servers), data.servers.map { server ->
            TileItem("server:${server.id}", Icons.Rounded.Dns, server.name, server.host, onHold = { heldServer = server }) {
                model.openServer(server)
            }
        } + listOf(
            TileItem("add", Icons.Rounded.Add, str(R.string.add_server)) { adding = true },
            TileItem("url", Icons.Rounded.Link, str(R.string.play_direct_url)) { openingUrl = true }
        )),
        TileRow(str(R.string.nav_favorites), data.places.map { place ->
            placeTile(place, { heldFavorite = place }) { model.openFavorite(place) }
        }),
        TileRow(str(R.string.found_on_network), found.map { device ->
            TileItem("lan:${device.protocol}:${device.uri}", Icons.Rounded.Lan, device.name, device.host, AvpColors.Secondary,
                onHold = { heldDevice = device }.takeIf { device.protocol != NetworkProtocol.UPNP }) { model.openDiscoveredDevice(device) }
        } + TileItem("scan", Icons.Rounded.Radar, str(if (scanning) R.string.searching_short else R.string.search_again)) {
            if (!scanning) model.startLanDiscovery()
        }),
        TileRow(str(R.string.watched_recently), data.watched.map { entry ->
            TileItem("video:${entry.uri}", if (entry.completed) Icons.Rounded.CheckCircle else Icons.Rounded.PlayCircleFilled,
                cleanTitle(entry.title), if (entry.completed) str(R.string.watched) else timeLeft(entry), AvpColors.Secondary, entry.uri,
                if (entry.completed) 0f else entry.progressFraction, onHold = { heldVideo = entry }) { model.playFromHistory(entry) }
        })
    )
    TileRows("library", rows, model.focusMemory)
}

/** How many channels the open source or list has, shown in the menu to leave the page to the channels. */
@Composable
internal fun LiveTvNote(model: MainViewModel, modifier: Modifier, short: Boolean) {
    val tab by model.liveTab.collectAsStateWithLifecycle()
    val state by model.iptvState.collectAsStateWithLifecycle()
    val channels = state.activeCountryGroup?.channels?.size ?: state.totalChannels
    if (tab != LiveTab.BROWSE || state.isLoading || channels == 0) return Spacer(modifier)
    val parts = listOfNotNull(
        str(R.string.channels_count, channels),
        str(R.string.hold_ok_options).takeIf { !short },
        str(R.string.auto_updating).takeIf { state.isBackgroundUpdating && !short }
    )
    Text(parts.joinToString("  •  "), modifier, color = AvpColors.TextSecondary, style = MaterialTheme.typography.bodyMedium,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The user's own channels first; every other source is one step to the side. [browse] shows the opened source. */
@Composable
internal fun ModernLiveTv(model: MainViewModel, onChannelLists: () -> Unit, browse: @Composable () -> Unit) {
    val data = model.home.collectAsStateWithLifecycle().value ?: return
    val logos = channelLogos(model, data)
    val tab by model.liveTab.collectAsStateWithLifecycle()
    val state by model.iptvState.collectAsStateWithLifecycle()
    val choosing = remember { mutableStateOf(false) }
    val keepFocus = remember { { choosing.value } }
    var heldFavorite by remember { mutableStateOf<FavoriteEntity?>(null) }
    var heldRecent by remember { mutableStateOf<WatchHistoryEntity?>(null) }

    fun sourceName(source: IptvSource) = if (source == IptvSource.COUNTRIES) str(R.string.iptv_source_countries) else source.label
    heldFavorite?.let { held -> FavoriteActions(model, held, data.channels) { heldFavorite = null } }
    var clearing by remember { mutableStateOf(false) }
    if (clearing) ClearRecentDialog(model) { clearing = false }
    RecentChannelActions(model, heldRecent, data.channels) { heldRecent = null }

    Column(Modifier.fillMaxSize()) {
        if (tab != LiveTab.BROWSE || state.activeCountryGroup == null) {
            // The best-known services first, then all the others.
            val sources = (listOf(IptvSource.COUNTRIES, IptvSource.PLUTO, IptvSource.PLEX, IptvSource.ROKU) + IptvSource.entries).distinct()
            ChipBar(
                listOf(
                    Chip("mine", str(R.string.my_channels)) { model.selectLiveTab(LiveTab.MINE) },
                    Chip("recent", str(R.string.recent_channels)) { model.selectLiveTab(LiveTab.RECENT) },
                    Chip("lists", str(R.string.channel_lists), needsOk = true, onClick = onChannelLists)
                ) + sources.map { source -> Chip(source.name, sourceName(source), color = SourceColors.of(source)) { model.selectLiveSource(source) } },
                when (tab) { LiveTab.MINE -> "mine"; LiveTab.RECENT -> "recent"; LiveTab.BROWSE -> state.source.name },
                onFocused = { choosing.value = it }
            )
        }
        CompositionLocalProvider(LocalKeepFocus provides keepFocus) {
            when (tab) {
                LiveTab.BROWSE -> browse()
                LiveTab.MINE -> ChannelGrid("mine", data.channels.map { channel ->
                    TileItem("fav:${channel.id}", Icons.Rounded.LiveTv, channel.alias, channel.path,
                        SourceColors.of(channel.path), stripe = SourceColors.of(channel.path), logo = logos[channel.fullUri], preview = channel.fullUri, onHold = { heldFavorite = channel }) { model.playFavoriteChannel(channel) }
                }, str(R.string.no_my_channels), model)
                LiveTab.RECENT -> Column {
                    if (data.recentChannels.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 4.dp), Arrangement.End) {
                        AvpTextPill(Icons.Rounded.DeleteSweep, str(R.string.clear_recent)) { clearing = true }
                    }
                    ChannelGrid("recent", data.recentChannels.map { entry ->
                    TileItem("video:${entry.uri}", Icons.Rounded.LiveTv, entry.title, entry.parentPath,
                        SourceColors.of(entry.parentPath), stripe = SourceColors.of(entry.parentPath), logo = logos[entry.uri], preview = entry.uri, onHold = { heldRecent = entry }) { model.playRecentChannel(entry) }
                    }, str(R.string.no_recent_channels), model)
                }
            }
        }
    }
}

@Composable
private fun ChannelGrid(page: String, items: List<TileItem>, emptyText: String, model: MainViewModel) {
    val afterRemoval = rememberRemovalFocus(page, model.focusMemory, items.map { it.key })
    val browseFocus = remember { FocusRequester() }
    var hadItems by remember(page) { mutableStateOf(false) }
    LaunchedEffect(page, items.isEmpty()) {
        if (items.isNotEmpty()) hadItems = true
        else if (hadItems) { withFrameNanos { }; withFrameNanos { }; runCatching { browseFocus.requestFocus() } }
    }
    if (items.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Text(emptyText, style = MaterialTheme.typography.titleMedium, color = AvpColors.TextSecondary)
            Box(Modifier.focusRequester(browseFocus).focusGroup()) {
                AvpTextPill(Icons.Rounded.Public, str(R.string.browse_channels), primary = true) { model.selectLiveSource(IptvSource.COUNTRIES) }
            }
        }
        return
    }
    val start = rememberStartFocus(page, model.focusMemory, items.map { it.key })
    val first = remember(page) { items.indexOfFirst { it.key == start.target }.coerceAtLeast(0) }
    LazyVerticalGrid(
        GridCells.Adaptive(190.dp), Modifier.fillMaxSize(), rememberLazyGridState(first),
        contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 10.dp, bottom = 36.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        itemsIndexed(items, key = { _, item -> item.key }) { _, item ->
            PageTile(item, with(start) { afterRemoval(item.key).tracked(item.key) }.fillMaxWidth())
        }
    }
}
