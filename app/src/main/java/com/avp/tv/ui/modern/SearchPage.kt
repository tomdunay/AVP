package com.avp.tv.ui.modern

import android.os.SystemClock
import com.avp.tv.ui.iptv.SearchCheckState
import android.content.pm.PackageManager
import androidx.compose.ui.platform.LocalContext
import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.*
import com.avp.tv.R
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.data.iptv.IptvSource
import com.avp.tv.data.model.cleanTitle
import com.avp.tv.data.network.IndexedFile
import com.avp.tv.data.network.findFiles
import com.avp.tv.i18n.str
import com.avp.tv.ui.MainViewModel
import com.avp.tv.ui.components.AvpContextDialog
import com.avp.tv.ui.components.AvpDialogActionRow
import com.avp.tv.ui.components.AvpSearchBar
import com.avp.tv.ui.components.AvpTextPill
import com.avp.tv.ui.iptv.ChannelSearch
import com.avp.tv.ui.iptv.foldText
import com.avp.tv.ui.iptv.searchCatalog
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/** One search over the saved servers and every live channel. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchPage(model: MainViewModel, hiddenChannels: Set<String>, showFiles: Boolean, showChannels: Boolean) {
    val query by model.searchQuery.collectAsStateWithLifecycle()
    val index by model.indexState.collectAsStateWithLifecycle()
    val favorites by model.favoriteUris.collectAsStateWithLifecycle()
    val term = foldText(query)
    val hasTerm = term.length >= 2

    var files by remember { mutableStateOf(emptyList<IndexedFile>()) }
    var check by remember { mutableStateOf(SearchCheckState()) }
    val channels = check.working
    var catalog by remember { mutableStateOf<ChannelSearch?>(null) }
    var channelsLoading by remember { mutableStateOf(showChannels) }
    var heldFile by remember { mutableStateOf<IndexedFile?>(null) }
    var heldChannel by remember { mutableStateOf<IptvChannel?>(null) }

    val names by produceState(emptyList<Pair<String, IndexedFile>>(), index.files) {
        value = withContext(Dispatchers.Default) { index.files.map { searchName(it) to it } }
    }
    LaunchedEffect(term, names) {
        delay(120)
        files = if (hasTerm && showFiles) withContext(Dispatchers.Default) { findFiles(names, term) } else emptyList()
    }
    // The channel lists are only fetched once something is being searched for.
    LaunchedEffect(hasTerm) {
        if (!hasTerm || !showChannels || (catalog != null && !channelsLoading)) return@LaunchedEffect
        val state = model.iptvState.value
        searchCatalog(state.source, state.countries, model::loadSearchSource).flowOn(Dispatchers.Default).collect { catalog = it }
        channelsLoading = false
    }
    // Go online after a pause in the typing; sources that arrive later need no pause of their own.
    val typedAt = remember(term) { SystemClock.elapsedRealtime() }
    LaunchedEffect(term, catalog, favorites, hiddenChannels) {
        if (!hasTerm) {
            check = SearchCheckState()
            return@LaunchedEffect
        }
        check = check.copy(done = false)
        delay(120)
        val found = withContext(Dispatchers.Default) { catalog?.find(query, hiddenChannels, favorites).orEmpty() }
        model.searchCheck.run(found, (typedAt + 470L - SystemClock.elapsedRealtime()).coerceAtLeast(0L)) { check = it }
    }

    val packages = LocalContext.current.packageManager
    val onTv = remember { packages.hasSystemFeature(PackageManager.FEATURE_LEANBACK) || !packages.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) }
    // The TV's own keyboard, for speaking a search or for other alphabets.
    var systemKeyboard by remember { mutableStateOf(false) }
    val keypad = onTv && !systemKeyboard
    fun changeQuery(text: String) {
        model.focusMemory.remove("search")
        model.searchQuery.value = text
    }
    val fieldFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val imeVisible = WindowInsets.isImeVisible
    var fieldFocused by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    val remembered = remember { model.focusMemory["search"] }
    var toResults by remember { mutableStateOf(remembered != null && query.isNotBlank()) }
    val keys = files.map { "file:${it.uri}" } + channels.map { "tv:${it.streamUrl}" }
    // Coming back from a video highlights that result again.
    val target = remembered?.takeIf { it in keys } ?: keys.firstOrNull()
    val listState = rememberLazyListState()

    fun finishTyping() {
        typing = false
        keyboard?.hide()
        systemKeyboard = false
        if (hasTerm) toResults = true
    }
    LaunchedEffect(keypad) {
        if (toResults) return@LaunchedEffect
        withFrameNanos { }
        runCatching { fieldFocus.requestFocus() }
    }
    // TV keyboards can close on Back without the app seeing the key.
    LaunchedEffect(imeVisible, fieldFocused) {
        if (fieldFocused && imeVisible) typing = true
        else if (typing && !imeVisible) {
            typing = false
            systemKeyboard = false
            if (fieldFocused && hasTerm) toResults = true
        }
    }
    LaunchedEffect(toResults, target) {
        if (!toResults || target == null) return@LaunchedEffect
        val fileAt = files.indexOfFirst { "file:${it.uri}" == target }
        val row = if (fileAt >= 0) 1 + fileAt
            else (if (files.isEmpty()) 0 else files.size + 1) + 1 + channels.indexOfFirst { "tv:${it.streamUrl}" == target }
        listState.scrollToItem((row - 1).coerceAtLeast(0))
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.key == target } }.first { it }
        withFrameNanos { }
        if (runCatching { firstFocus.requestFocus() }.isSuccess) toResults = false
    }

    heldFile?.let { file ->
        AvpContextDialog(cleanTitle(file.name), onDismiss = { heldFile = null }) { first ->
            AvpDialogActionRow(Icons.Rounded.FolderOpen, str(R.string.open_folder), modifier = Modifier.focusRequester(first)) {
                heldFile = null; model.openIndexedFolder(file)
            }
        }
    }
    heldChannel?.let { channel ->
        val saved = channel.streamUrl in favorites
        AvpContextDialog(channel.name, onDismiss = { heldChannel = null }) { first ->
            AvpDialogActionRow(if (saved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                str(if (saved) R.string.remove_from_favorites else R.string.add_to_favorites), tint = AvpColors.FavoriteGold,
                modifier = Modifier.focusRequester(first)) { heldChannel = null; model.toggleFavoriteIptvChannel(channel) }
            AvpDialogActionRow(Icons.Rounded.PlaylistAdd, str(R.string.add_to_list)) { heldChannel = null; model.chooseChannelList(channel) }
        }
    }

    val placeholder = str(when {
        showFiles && showChannels -> R.string.search_everything
        showFiles -> R.string.videos_and_folders
        else -> R.string.search_countries_channels
    })
    val searchBar = @Composable {
        AvpSearchBar(
            visible = true, query = query, placeholder = placeholder,
            modifier = Modifier.focusRequester(fieldFocus).onFocusChanged { fieldFocused = it.hasFocus }.onPreviewKeyEvent { event ->
                val key = event.nativeKeyEvent
                if (key.keyCode != KeyEvent.KEYCODE_DPAD_DOWN || keys.isEmpty()) return@onPreviewKeyEvent false
                if (key.action == KeyEvent.ACTION_UP) finishTyping()
                true
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { finishTyping() }),
            onQueryChange = ::changeQuery
        )
    }
    val status = @Composable {
        if (showFiles) Row(Modifier.fillMaxWidth().then(if (keypad) Modifier.padding(top = 4.dp) else Modifier), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(
                when {
                    index.scanning != null -> str(R.string.index_scanning, index.scanning.orEmpty(), index.folders)
                    index.unreachable.isNotEmpty() -> str(R.string.index_unreachable, index.unreachable.joinToString())
                    else -> str(R.string.index_ready, index.files.count { !it.isDirectory })
                },
                Modifier.weight(1f), color = AvpColors.TextSecondary, style = MaterialTheme.typography.bodyMedium,
                maxLines = if (keypad) 2 else 1, overflow = TextOverflow.Ellipsis
            )
            if (index.scanning == null) AvpTextPill(Icons.Rounded.Refresh, str(R.string.index_update)) { model.refreshIndex(force = true) }
        }
    }
    val results: @Composable ColumnScope.() -> Unit = {
        Spacer(Modifier.height(6.dp))
        if (hasTerm && channelsLoading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = AvpColors.Secondary,
            trackColor = AvpColors.Divider)
        if (hasTerm && keys.isEmpty() && !channelsLoading && check.done && index.scanning == null) {
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text(str(if (check.offline > 0) R.string.only_offline_found else R.string.nothing_found, query.trim()), color = AvpColors.TextSecondary, style = MaterialTheme.typography.titleMedium)
            }
        }
        LazyColumn(Modifier.fillMaxSize(), listState, PaddingValues(top = 6.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            fun mark(key: String) = Modifier.then(if (key == target) Modifier.focusRequester(firstFocus) else Modifier)
                .onFocusChanged { if (it.hasFocus) model.focusMemory["search"] = key }
            if (files.isNotEmpty()) {
                item(key = "files") { Heading(str(R.string.videos_and_folders)) }
                itemsIndexed(files, key = { _, file -> "file:${file.uri}" }) { _, file ->
                    ResultRow(if (file.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Movie, cleanTitle(file.name),
                        file.parentPath.replace("/", "  ›  "), AvpColors.PrimaryGlow, mark("file:${file.uri}"),
                        { heldFile = file }.takeIf { !file.isDirectory }) { model.openIndexed(file) }
                }
            }
            if (channels.isNotEmpty() || (check.total > 0 && !check.done)) {
                item(key = "channels") {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Heading(str(R.string.nav_live_tv))
                        val note = if (!check.done) str(R.string.checking_streams, check.checked, check.total)
                            else if (check.offline > 0) str(R.string.offline_left_out, check.offline) else ""
                        Text(note, color = AvpColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                itemsIndexed(channels, key = { _, channel -> "tv:${channel.streamUrl}" }) { position, channel ->
                    ResultRow(Icons.Rounded.LiveTv, channel.name,
                        listOf(IptvSource.displayName(channel.country), channel.category).filter { it.isNotBlank() }.distinct().joinToString("  ·  "),
                        SourceColors.of(channel.country), mark("tv:${channel.streamUrl}"), { heldChannel = channel }) {
                        model.playIptvChannel(channel, channels, position)
                    }
                }
            }
        }
    }
    if (!keypad) Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 8.dp)) {
        searchBar()
        status()
        results()
    } else Row(Modifier.fillMaxSize().padding(start = 32.dp, end = 32.dp, top = 8.dp), Arrangement.spacedBy(24.dp)) {
        Column(Modifier.width(296.dp)) {
            SearchKeypad(query, placeholder, Modifier.focusRequester(fieldFocus), { edit -> changeQuery(edit(model.searchQuery.value)) }) { systemKeyboard = true }
            status()
        }
        Column(Modifier.weight(1f), content = results)
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 6.dp, bottom = 2.dp), color = AvpColors.TextPrimary,
    style = MaterialTheme.typography.titleMedium)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ResultRow(icon: ImageVector, title: String, detail: String, tint: Color, modifier: Modifier,
    onHold: (() -> Unit)?, onClick: () -> Unit) {
    Surface(
        onClick = onClick, onLongClick = onHold, modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)), scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        colors = ClickableSurfaceDefaults.colors(containerColor = AvpColors.Surface, focusedContainerColor = AvpColors.SurfaceFocused,
            contentColor = AvpColors.TextPrimary, focusedContentColor = Color.White),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, AvpColors.PrimaryGlow), shape = RoundedCornerShape(12.dp)))
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(22.dp), tint = tint)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Found by the title on screen ("Slow Horses S1 E4") as well as by the file's own name ("S01E04"). */
internal fun searchName(file: IndexedFile): String = foldText(cleanTitle(file.name) + " " + file.name.replace('.', ' '))
