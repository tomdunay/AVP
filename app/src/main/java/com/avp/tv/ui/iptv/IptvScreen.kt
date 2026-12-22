package com.avp.tv.ui.iptv

import com.avp.tv.i18n.str
import com.avp.tv.R
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import kotlinx.coroutines.flow.first
import androidx.compose.material.icons.rounded.Close
import kotlinx.coroutines.flow.flowOn
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.avp.tv.ui.theme.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.iptv.ChannelLogoCache
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.data.iptv.IptvCountryGroup
import com.avp.tv.data.iptv.IptvSource
import com.avp.tv.ui.IptvUiState
import com.avp.tv.ui.components.AvpAlphabetRail
import com.avp.tv.ui.components.AvpContextDialog
import com.avp.tv.ui.components.AvpDialogActionRow
import com.avp.tv.ui.components.AvpDialogButton
import com.avp.tv.ui.components.AvpDialogContainer
import com.avp.tv.ui.components.AvpErrorState
import com.avp.tv.ui.components.AvpIconPill
import com.avp.tv.ui.components.AvpSearchBar
import com.avp.tv.ui.components.AvpTextPill
import com.avp.tv.ui.components.AvpTextField
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun iptvCardColors(isPinned: Boolean = false) = ClickableSurfaceDefaults.colors(
    containerColor = if (isPinned) AvpColors.SurfaceElevated.copy(alpha = 0.92f) else AvpColors.Surface.copy(alpha = 0.88f),
    focusedContainerColor = AvpColors.SurfaceFocused,
    contentColor = AvpColors.TextPrimary,
    focusedContentColor = Color.White
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun iptvCardBorder(isPinned: Boolean = false) = ClickableSurfaceDefaults.border(
    border = if (isPinned) Border(BorderStroke(1.dp, AvpColors.Primary.copy(alpha = 0.45f))) else Border.None,
    focusedBorder = Border(BorderStroke(2.dp, AvpColors.PrimaryGlow))
)

@Composable
private fun ChannelStatusBadge(
    isDead: Boolean,
    isHidden: Boolean = false,
    isAlive: Boolean = false,
    compact: Boolean = false
) {
    val bgColor = when {
        isHidden -> AvpColors.TextMuted.copy(alpha = 0.22f)
        isDead -> AvpColors.Danger.copy(alpha = 0.2f)
        isAlive -> AvpColors.Secondary.copy(alpha = 0.16f)
        else -> AvpColors.TextMuted.copy(alpha = 0.16f)
    }
    val fgColor = when {
        isHidden -> AvpColors.TextSecondary
        isDead -> AvpColors.Danger
        isAlive -> AvpColors.Secondary
        else -> AvpColors.TextMuted
    }
    val label = when {
        isHidden -> str(R.string.badge_hidden)
        isDead -> str(R.string.badge_offline)
        isAlive -> str(R.string.badge_live)
        else -> str(R.string.badge_unknown)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(if (compact) 5.dp else 6.dp))
            .background(bgColor)
            .padding(horizontal = if (compact) 6.dp else 8.dp, vertical = if (compact) 2.dp else 3.dp)
    ) {
        Text(
            text = label,
            style = if (compact || isHidden) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            color = fgColor
        )
    }
}

private fun <T> buildPinnedAwareLetterMap(
    items: List<T>,
    isPinned: (T) -> Boolean,
    firstLetter: (T) -> Char
): Map<Char, Int> {
    val map = LinkedHashMap<Char, Int>()
    items.forEachIndexed { idx, item ->
        if (!isPinned(item)) map.putIfAbsent(firstLetter(item), idx)
    }
    items.forEachIndexed { idx, item ->
        map.putIfAbsent(firstLetter(item), idx)
    }
    return map
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
fun IptvScreen(
    state: IptvUiState,
    favoriteUris: Set<String>,
    pinnedCountries: Set<String>,
    pinnedChannels: Set<String>,
    hiddenChannels: Set<String>,
    channelGridView: Boolean,
    onToggleChannelGridView: () -> Unit,
    onSelectCountry: (String?, Int?) -> Unit,
    onPlayChannel: (IptvChannel, List<IptvChannel>, Int) -> Unit,
    onToggleFavoriteChannel: (IptvChannel) -> Unit,
    onToggleFavoriteCountry: (String) -> Unit,
    onTogglePinCountryToTop: (String) -> Unit,
    onTogglePinChannelToTop: (IptvChannel) -> Unit,
    onToggleHideChannel: (IptvChannel) -> Unit,
    onToggleShowHiddenChannels: () -> Unit,
    onUnhideAllChannels: () -> Unit,
    onCheckCountryStreams: () -> Unit,
    onHideOfflineChannels: () -> Unit,
    onSelectCategory: (String?) -> Unit,
    directory: ChannelDirectory,
    loadSearchSource: suspend (IptvSource) -> Result<List<IptvCountryGroup>>,
    onUpdateSearch: (String) -> Unit,
    onRefresh: () -> Unit,
    onAddCustomM3uUrl: (String) -> Unit
) {
    val activeGroup = state.activeCountryGroup
    val query = state.searchQuery.trim()
    val firstMatch = remember { FocusRequester() }
    val headerActions = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val imeVisible = WindowInsets.isImeVisible
    var searchFocused by remember { mutableStateOf(false) }
    var editingWithIme by remember { mutableStateOf(false) }
    var focusRequested by remember(state.source, query) { mutableStateOf(false) }
    var noMatches by remember(state.source, query) { mutableStateOf(false) }
    val canMove = query.isNotEmpty() && !noMatches

    fun finishSearch() {
        editingWithIme = false
        keyboard?.hide()
        if (canMove) focusRequested = true
    }

    // TV keyboards can consume Back before Compose receives the normal key event.
    fun handleBack(key: android.view.KeyEvent): Boolean {
        if (!canMove || key.keyCode != android.view.KeyEvent.KEYCODE_BACK) return false
        if (key.action == android.view.KeyEvent.ACTION_UP && !key.isCanceled) finishSearch()
        return true
    }
    BackHandler(enabled = searchFocused && canMove) { finishSearch() }
    LaunchedEffect(imeVisible, searchFocused) {
        if (searchFocused && imeVisible) editingWithIme = true
        else if (editingWithIme) {
            editingWithIme = false
            if (searchFocused && canMove) focusRequested = true
        }
    }
    val numbers by directory.numbers.collectAsState()
    var editing by remember { mutableStateOf<IptvChannel?>(null) }
    var cachedIndex by remember(state.source, state.countries, state.isBackgroundUpdating) { mutableStateOf<ChannelSearch?>(null) }
    editing?.let { channel ->
        ChannelEditor(directory, channel, numbers[channel.streamUrl]) { editing = null }
    }
    var showAddM3uDialog by remember { mutableStateOf(false) }
    var contextChannel by remember { mutableStateOf<IptvChannel?>(null) }
    var contextCountry by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(horizontal = 28.dp, vertical = 20.dp)
    ) {
        // Above the header, so moving up from the list reaches the buttons without opening the keyboard.
        AvpSearchBar(
            visible = true,
            query = state.searchQuery,
            placeholder = str(R.string.search_countries_channels),
            modifier = Modifier
                .onFocusChanged { searchFocused = it.hasFocus }
                .onPreInterceptKeyBeforeSoftKeyboard { handleBack(it.nativeKeyEvent) }
                .onPreviewKeyEvent { event ->
                    val key = event.nativeKeyEvent
                    if (canMove && key.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN) {
                        if (key.action == android.view.KeyEvent.ACTION_UP && !key.isCanceled) finishSearch()
                        true
                    } else handleBack(key)
                },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { finishSearch() }),
            onQueryChange = onUpdateSearch
        )

        // --- Header ---
        com.avp.tv.ui.components.AdaptiveHeader(heading = {
            if (activeGroup != null) {
                AvpIconPill(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = str(R.string.all_countries),
                    onClick = {
                        onSelectCountry(null, null)
                    }
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = activeGroup?.country?.let { IptvSource.displayName(it) }
                        ?: state.source.label.ifBlank { str(R.string.live_iptv) },
                    style = MaterialTheme.typography.displaySmall,
                    color = AvpColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val updatedHint = when {
                    state.isBackgroundUpdating -> str(R.string.auto_updating)
                    state.lastUpdatedMs > 0L -> {
                        val ageHours = ((System.currentTimeMillis() - state.lastUpdatedMs) / 3_600_000L).coerceAtLeast(0L)
                        if (ageHours == 0L) str(R.string.auto_updated_recently) else str(R.string.auto_updated_hours, ageHours)
                    }
                    else -> str(R.string.auto_updates_12h)
                }
                val subtitle = if (activeGroup != null) {
                    str(R.string.iptv_country_sub, activeGroup.channels.size, updatedHint)
                } else if (state.countries.isNotEmpty()) {
                    if (state.source == IptvSource.COUNTRIES) str(R.string.iptv_all_sub, state.countries.size, state.totalChannels, updatedHint)
                    else str(R.string.iptv_source_sub, state.countries.size, state.totalChannels)
                } else {
                    if (state.source == IptvSource.COUNTRIES) str(R.string.iptv_empty_sub) else ""
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AvpColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }, actionsModifier = Modifier.focusRequester(headerActions).focusGroup()) {
            if (state.isBackgroundUpdating) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = AvpColors.Secondary
                )
            }

            if (activeGroup != null) {
                val hiddenInCountryCount = remember(activeGroup.channels, hiddenChannels) {
                    activeGroup.channels.count { it.streamUrl in hiddenChannels }
                }
                val offlineVisibleCount = remember(activeGroup.channels, state.deadChannelUrls, hiddenChannels) {
                    activeGroup.channels.count { it.streamUrl in state.deadChannelUrls && it.streamUrl !in hiddenChannels }
                }
                AvpTextPill(
                    icon = Icons.Rounded.NetworkCheck,
                    label = if (state.isCheckingStreams) {
                        str(R.string.checking_streams, state.streamCheckCheckedCount, state.streamCheckTotalCount)
                    } else {
                        str(R.string.check_streams)
                    },
                    tint = if (state.isCheckingStreams) AvpColors.Secondary else AvpColors.TextPrimary,
                    onClick = onCheckCountryStreams
                )
                if (offlineVisibleCount > 0 && !state.isCheckingStreams) {
                    AvpTextPill(
                        icon = Icons.Rounded.VisibilityOff,
                        label = str(R.string.hide_offline_count, offlineVisibleCount),
                        tint = AvpColors.Danger,
                        onClick = onHideOfflineChannels
                    )
                }
                if (hiddenInCountryCount > 0 || state.showHiddenChannels) {
                    AvpTextPill(
                        icon = if (state.showHiddenChannels) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        label = if (state.showHiddenChannels) str(R.string.showing_hidden) else str(R.string.hidden_count, hiddenInCountryCount),
                        tint = if (state.showHiddenChannels) AvpColors.Secondary else AvpColors.TextSecondary,
                        onClick = onToggleShowHiddenChannels
                    )
                    if (state.showHiddenChannels && hiddenChannels.isNotEmpty()) {
                        AvpTextPill(
                            icon = Icons.Rounded.Refresh,
                            label = str(R.string.unhide_all),
                            tint = AvpColors.Primary,
                            onClick = onUnhideAllChannels
                        )
                    }
                }
                val isCountryPinned = "iptv-country://${activeGroup.country}" in favoriteUris
                AvpTextPill(
                    icon = if (isCountryPinned) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    label = if (isCountryPinned) str(R.string.pinned) else str(R.string.pin_country),
                    tint = if (isCountryPinned) AvpColors.FavoriteGold else AvpColors.TextPrimary,
                    onClick = { onToggleFavoriteCountry(activeGroup.country) }
                )
                AvpIconPill(
                    icon = if (channelGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                    contentDescription = if (channelGridView) str(R.string.list_view) else str(R.string.view_mode_grid),
                    tint = if (channelGridView) AvpColors.Primary else AvpColors.TextPrimary,
                    onClick = onToggleChannelGridView
                )
            }

            if (state.searchQuery.isNotEmpty()) {
                AvpIconPill(
                    icon = Icons.Rounded.Close,
                    contentDescription = str(R.string.action_clear),
                    onClick = { onUpdateSearch("") }
                )
            }

            if (activeGroup == null) {
                AvpTextPill(
                    icon = Icons.Rounded.Add,
                    label = str(R.string.add_m3u),
                    onClick = { showAddM3uDialog = true }
                )
            }

            AvpIconPill(
                icon = Icons.Rounded.Refresh,
                contentDescription = str(R.string.cd_refresh),
                onClick = onRefresh
            )
        }

        Spacer(Modifier.height(14.dp))

        // --- Body ---
        // The buttons sit to the right, so plain Up from the left side would skip them, land in
        // the search field and open the keyboard. Always stop at the buttons first.
        @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
        @Suppress("DEPRECATION")
        val upToButtons = Modifier.focusProperties {
            exit = { if (it == FocusDirection.Up) headerActions else FocusRequester.Default }
        }.focusGroup()
        Box(modifier = Modifier.weight(1f).fillMaxWidth().then(upToButtons)) {
            when {
                query.isNotEmpty() && !state.isLoading -> androidx.compose.runtime.key(state.source, state.countries) {
                    var index by remember { mutableStateOf(cachedIndex) }
                    var loading by remember { mutableStateOf(index == null) }
                    LaunchedEffect(Unit) {
                        if (index != null) return@LaunchedEffect
                        delay(180)
                        searchCatalog(state.source, state.countries, loadSearchSource)
                            .flowOn(kotlinx.coroutines.Dispatchers.Default)
                            .collect { index = it }
                        cachedIndex = index?.takeIf { it.missing == 0 }
                        loading = false
                    }
                    val excluded = if (state.showHiddenChannels) emptySet() else hiddenChannels
                    var matches by remember(query, excluded, favoriteUris, numbers) {
                        mutableStateOf<Pair<ChannelSearch, List<IptvChannel>>?>(null)
                    }
                    LaunchedEffect(query, excluded, favoriteUris, numbers) {
                        delay(120)
                        androidx.compose.runtime.snapshotFlow { index }.collect { search ->
                            if (search != null) matches = search to kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                search.find(query, excluded, favoriteUris, numbers)
                            }
                        }
                    }
                    val results = matches?.second
                    // Provider loading can finish before its last background search does.
                    val searching = loading || matches?.first !== index || results == null
                    Column(Modifier.fillMaxSize()) {
                        val missing = index?.missing ?: 0
                        if (missing > 0) Text(str(R.string.sources_unavailable, missing), color = AvpColors.TextSecondary)
                        if (searching && !results.isNullOrEmpty()) {
                            androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        val globalResults = results.orEmpty()
                        val listState = rememberLazyListState()
                        val firstKey = globalResults.firstOrNull()?.streamUrl
                        LaunchedEffect(focusRequested, firstKey, searching) {
                            noMatches = !searching && firstKey == null
                            if (noMatches) focusRequested = false
                            if (!focusRequested || firstKey == null) return@LaunchedEffect
                            // Item zero is a non-focusable count header. Scroll it into view
                            // before requesting the first channel, even after a long scroll.
                            listState.scrollToItem(0)
                            androidx.compose.runtime.snapshotFlow {
                                listState.layoutInfo.visibleItemsInfo.any { it.key == firstKey }
                            }.first { it }
                            firstMatch.requestFocus()
                            focusRequested = false
                        }
                        if (searching && globalResults.isEmpty()) {
                            androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                        } else if (globalResults.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = str(R.string.no_channels_match, query),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = AvpColors.TextSecondary
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                item(key = "global_header", contentType = "header") {
                                    Text(
                                        text = str(R.string.matching_channels_all, globalResults.size.toString()),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = AvpColors.Secondary,
                                        modifier = Modifier.padding(bottom = 6.dp)
                                    )
                                }
                                itemsIndexed(
                                    items = globalResults,
                                    key = { _, ch -> ch.streamUrl },
                                    contentType = { _, _ -> "global_channel" }
                                ) { index, channel ->
                                    val isFav = channel.streamUrl in favoriteUris
                                    val isDead = channel.streamUrl in state.deadChannelUrls
                                    Surface(
                                        onClick = { onPlayChannel(channel, globalResults, index) },
                                        onLongClick = { contextChannel = channel },
                                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                                        colors = ClickableSurfaceDefaults.colors(
                                            containerColor = AvpColors.Surface.copy(alpha = 0.88f),
                                            focusedContainerColor = AvpColors.SurfaceFocused,
                                            contentColor = AvpColors.TextPrimary,
                                            focusedContentColor = Color.White
                                        ),
                                        border = ClickableSurfaceDefaults.border(
                                            focusedBorder = Border(BorderStroke(2.dp, AvpColors.PrimaryGlow))
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                            .then(if (index == 0) Modifier.focusRequester(firstMatch) else Modifier)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.LiveTv,
                                                contentDescription = null,
                                                tint = if (isDead) AvpColors.Danger else AvpColors.Secondary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = channelLabel(channel, numbers),
                                                    style = MaterialTheme.typography.titleMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = buildString {
                                                        append(channel.country)
                                                        if (channel.category.isNotBlank()) append("  •  ${channel.category}")
                                                    },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = AvpColors.TextSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (isFav) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Star,
                                                    contentDescription = str(R.string.cd_favorite),
                                                    tint = AvpColors.FavoriteGold,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                            }
                                            ChannelStatusBadge(
                                                isDead = isDead,
                                                isAlive = channel.streamUrl in state.aliveChannelUrls
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                state.isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = AvpColors.Primary, strokeWidth = 3.dp)
                            Spacer(Modifier.height(14.dp))
                            Text(
                                if (state.source == IptvSource.COUNTRIES) str(R.string.loading_iptv_directory)
                                else str(R.string.iptv_source_loading, state.source.label),
                                color = AvpColors.TextSecondary
                            )
                        }
                    }
                }

                state.errorMessage != null && state.countries.isEmpty() -> {
                    AvpErrorState(
                        title = str(R.string.could_not_load_iptv),
                        message = state.errorMessage,
                        onRetry = onRefresh
                    )
                }

                activeGroup != null -> {
                    CountryChannelList(
                        group = activeGroup,
                        numbers = numbers,
                        isGridView = channelGridView,
                        selectedCategory = state.activeSelectedCategory,
                        onSelectCategory = onSelectCategory,
                        savedChannelIndex = state.activeSavedChannelIndex,
                        favoriteUris = favoriteUris,
                        pinnedChannels = pinnedChannels,
                        hiddenChannels = hiddenChannels,
                        showHiddenChannels = state.showHiddenChannels,
                        deadChannelUrls = state.deadChannelUrls,
                        aliveChannelUrls = state.aliveChannelUrls,
                        onPlayChannel = onPlayChannel,
                        onLongClickChannel = { ch -> contextChannel = ch }
                    )
                }

                else -> {
                    val filteredCountries = remember(state.countries, pinnedCountries) {
                        val base = state.countries
                        if (pinnedCountries.isEmpty()) base
                        else base.sortedByDescending { it.country in pinnedCountries }
                    }
                    val gridState = rememberLazyGridState()
                    val restoreCountryFocus = remember { FocusRequester() }
                    val restoreGridIdx = state.savedCountryGridIndex.coerceIn(0, (filteredCountries.size - 1).coerceAtLeast(0))

                    // Not keyed on size: a background refresh must not pull focus back while browsing.
                    LaunchedEffect(state.source, filteredCountries.isNotEmpty(), state.savedCountryGridIndex) {
                        if (filteredCountries.isNotEmpty()) {
                            gridState.scrollToItem(restoreGridIdx)
                            androidx.compose.runtime.snapshotFlow {
                                gridState.layoutInfo.visibleItemsInfo.any { it.index == restoreGridIdx }
                            }.first { it }
                            runCatching { restoreCountryFocus.requestFocus() }
                        }
                    }

                    if (filteredCountries.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = str(R.string.no_countries_match, query),
                                style = MaterialTheme.typography.titleMedium,
                                color = AvpColors.TextSecondary
                            )
                        }
                    } else {
                        val countryLetterMap = remember(filteredCountries, pinnedCountries) {
                            buildPinnedAwareLetterMap(
                                items = filteredCountries,
                                isPinned = { it.country in pinnedCountries },
                                firstLetter = { g ->
                                    val ch = IptvSource.displayName(g.country).trimStart().firstOrNull()?.uppercaseChar() ?: '#'
                                    if (ch in 'A'..'Z') ch else '#'
                                }
                            )
                        }
                        val gridScope = rememberCoroutineScope()

                        Row(modifier = Modifier.fillMaxSize()) {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 210.dp),
                                state = gridState,
                                contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp, end = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f).fillMaxHeight()
                            ) {
                                gridItemsIndexed(
                                    items = filteredCountries,
                                    key = { _, g -> g.country },
                                    contentType = { _, _ -> "country_card" }
                                ) { idx, group ->
                                    val isFav = "iptv-country://${group.country}" in favoriteUris
                                    val isTopPinned = group.country in pinnedCountries
                                    CountryCard(
                                        group = group,
                                        isFavorite = isFav,
                                        isPinnedToTop = isTopPinned,
                                        modifier = if (idx == restoreGridIdx) Modifier.focusRequester(restoreCountryFocus) else Modifier,
                                        onClick = {
                                            onSelectCountry(group.country, idx)
                                        },
                                        onLongClick = { contextCountry = group.country }
                                    )
                                }
                            }

                            if (filteredCountries.size >= 12 && countryLetterMap.size >= 3) {
                                AvpAlphabetRail(
                                    letterIndexMap = countryLetterMap,
                                    onJumpToLetter = { _, targetIdx ->
                                        gridScope.launch { gridState.scrollToItem(targetIdx) }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddM3uDialog) {
        AddM3uDialog(
            onDismiss = { showAddM3uDialog = false },
            onAdd = { url ->
                showAddM3uDialog = false
                onAddCustomM3uUrl(url)
            }
        )
    }

    contextChannel?.let { channel ->
        val isFav = channel.streamUrl in favoriteUris
        val isPinnedTop = channel.streamUrl in pinnedChannels
        val isHidden = channel.streamUrl in hiddenChannels
        ChannelContextDialog(
            title = channelLabel(channel, numbers),
            onEdit = { contextChannel = null; editing = channel },
            pinLabel = if (isPinnedTop) str(R.string.unpin_channel_top) else str(R.string.pin_channel_top),
            isPinnedTop = isPinnedTop,
            favoriteLabel = if (isFav) str(R.string.remove_channel_favorites) else str(R.string.add_channel_favorites),
            isFavorite = isFav,
            hideLabel = if (isHidden) str(R.string.unhide_channel) else str(R.string.hide_channel),
            isHidden = isHidden,
            onDismiss = { contextChannel = null },
            onTogglePinTop = {
                onTogglePinChannelToTop(channel)
                contextChannel = null
            },
            onToggleFavorite = {
                onToggleFavoriteChannel(channel)
                contextChannel = null
            },
            onToggleHide = {
                onToggleHideChannel(channel)
                contextChannel = null
            }
        )
    }

    contextCountry?.let { country ->
        val isFav = "iptv-country://$country" in favoriteUris
        val isPinnedTop = country in pinnedCountries
        ChannelContextDialog(
            title = "$country (IPTV)",
            pinLabel = if (isPinnedTop) str(R.string.unpin_country_top) else str(R.string.pin_country_top),
            isPinnedTop = isPinnedTop,
            favoriteLabel = if (isFav) str(R.string.remove_country_favorites) else str(R.string.add_country_favorites),
            isFavorite = isFav,
            onDismiss = { contextCountry = null },
            onTogglePinTop = {
                onTogglePinCountryToTop(country)
                contextCountry = null
            },
            onToggleFavorite = {
                onToggleFavoriteCountry(country)
                contextCountry = null
            }
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CountryCard(
    group: IptvCountryGroup,
    isFavorite: Boolean,
    isPinnedToTop: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.035f),
        colors = iptvCardColors(isPinnedToTop),
        border = iptvCardBorder(isPinnedToTop),
        modifier = modifier
            .fillMaxWidth()
            .height(94.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AvpColors.Primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = null,
                    tint = AvpColors.Primary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = IptvSource.displayName(group.country),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = str(R.string.channels_count, group.channels.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = AvpColors.Secondary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isPinnedToTop) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = str(R.string.pinned_to_top),
                        tint = AvpColors.PrimaryGlow,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (isFavorite) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = str(R.string.favorite_country),
                        tint = AvpColors.FavoriteGold,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CountryChannelList(
    numbers: Map<String, Int>,
    group: IptvCountryGroup,
    isGridView: Boolean,
    selectedCategory: String?,
    onSelectCategory: (String?) -> Unit,
    savedChannelIndex: Int,
    favoriteUris: Set<String>,
    pinnedChannels: Set<String>,
    hiddenChannels: Set<String>,
    showHiddenChannels: Boolean,
    deadChannelUrls: Set<String>,
    aliveChannelUrls: Set<String>,
    onPlayChannel: (IptvChannel, List<IptvChannel>, Int) -> Unit,
    onLongClickChannel: (IptvChannel) -> Unit
) {
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val restoreFocusRequester = remember { FocusRequester() }

    val baseUnfilteredChannels = remember(group.channels, hiddenChannels, showHiddenChannels) {
        if (showHiddenChannels) group.channels
        else group.channels.filter { it.streamUrl !in hiddenChannels }
    }

    val availableCategories = remember(baseUnfilteredChannels) {
        val counts = LinkedHashMap<String, Int>()
        for (ch in baseUnfilteredChannels) {
            val cat = ch.category.trim()
            if (cat.isNotBlank()) {
                counts[cat] = (counts[cat] ?: 0) + 1
            }
        }
        counts.entries
            .filter { it.value >= 2 }
            .sortedByDescending { it.value }
            .take(10)
            .map { it.key to it.value }
    }

    val visibleChannels = remember(baseUnfilteredChannels, selectedCategory, pinnedChannels, deadChannelUrls) {
        val byCat = if (selectedCategory == null) baseUnfilteredChannels
        else baseUnfilteredChannels.filter { it.category.equals(selectedCategory, ignoreCase = true) }
        byCat.sortedWith(
            compareByDescending<IptvChannel> { it.streamUrl in pinnedChannels }
                .thenBy { it.streamUrl in deadChannelUrls }
        )
    }

    val restoreIdx = savedChannelIndex.coerceIn(0, (visibleChannels.size - 1).coerceAtLeast(0))

    // Restore exact channel scroll & D-pad focus when returning from a live stream!
    LaunchedEffect(group.country, savedChannelIndex, isGridView, visibleChannels.isNotEmpty()) {
        if (visibleChannels.isNotEmpty()) {
            if (isGridView) {
                gridState.scrollToItem(restoreIdx)
            } else {
                listState.scrollToItem(restoreIdx)
            }
            androidx.compose.runtime.snapshotFlow {
                if (isGridView) gridState.layoutInfo.visibleItemsInfo.any { it.index == restoreIdx }
                else listState.layoutInfo.visibleItemsInfo.any { it.index == restoreIdx }
            }.first { it }
            runCatching { restoreFocusRequester.requestFocus() }
        }
    }

    // Reset scroll to top only when the user actually changes category filter chips (not on initial
    // composition when returning from playback, which would clobber scrollToItem(restoreIdx)).
    var previousCategory by remember(group.country) { mutableStateOf(selectedCategory) }
    LaunchedEffect(selectedCategory) {
        if (selectedCategory != previousCategory) {
            previousCategory = selectedCategory
            if (visibleChannels.isNotEmpty()) {
                if (isGridView) {
                    gridState.scrollToItem(0)
                } else {
                    listState.scrollToItem(0)
                }
            }
        }
    }

    // Clear stale category filter if hiding channels removed all items in the selected category
    LaunchedEffect(selectedCategory, availableCategories, baseUnfilteredChannels) {
        if (selectedCategory != null && (
                availableCategories.size < 2 ||
                    baseUnfilteredChannels.none { it.category.equals(selectedCategory, ignoreCase = true) }
                )
        ) {
            onSelectCategory(null)
        }
    }

    val letterIndexMap = remember(visibleChannels, pinnedChannels) {
        buildPinnedAwareLetterMap(
            items = visibleChannels,
            isPinned = { it.streamUrl in pinnedChannels },
            firstLetter = { it.firstLetter }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (availableCategories.size >= 2) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item(key = "cat_all") {
                    CategoryFilterChip(
                        label = str(R.string.all_count, baseUnfilteredChannels.size),
                        selected = selectedCategory == null,
                        onClick = { onSelectCategory(null) }
                    )
                }
                itemsIndexed(availableCategories, key = { _, pair -> "cat_${pair.first}" }) { _, (cat, count) ->
                    CategoryFilterChip(
                        label = "$cat ($count)",
                        selected = selectedCategory == cat,
                        onClick = { onSelectCategory(if (selectedCategory == cat) null else cat) }
                    )
                }
            }
        }

        if (visibleChannels.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = str(R.string.no_channels_in, selectedCategory ?: str(R.string.this_country)),
                    style = MaterialTheme.typography.titleMedium,
                    color = AvpColors.TextSecondary
                )
            }
            return@Column
        }

        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
        if (isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                state = gridState,
                contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp, end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).fillMaxHeight()
            ) {
                gridItemsIndexed(
                    items = visibleChannels,
                    key = { _, ch -> ch.id },
                    contentType = { _, _ -> "iptv_channel_grid" }
                ) { index, channel ->
                    val isFav = channel.streamUrl in favoriteUris
                    val isTopPinned = channel.streamUrl in pinnedChannels
                    val isDead = channel.streamUrl in deadChannelUrls
                    val isHidden = channel.streamUrl in hiddenChannels
                    Surface(
                        onClick = { onPlayChannel(channel, visibleChannels, index) },
                        onLongClick = { onLongClickChannel(channel) },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
                        colors = iptvCardColors(isTopPinned),
                        border = iptvCardBorder(isTopPinned),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(102.dp)
                            .then(if (index == restoreIdx) Modifier.focusRequester(restoreFocusRequester) else Modifier)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                ChannelLogoBadge(
                                    logoUrl = channel.logoUrl,
                                    isDead = isDead,
                                    size = 32.dp
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isTopPinned) {
                                        Icon(
                                            imageVector = Icons.Rounded.PushPin,
                                            contentDescription = str(R.string.pinned),
                                            tint = AvpColors.PrimaryGlow,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    if (isFav) {
                                        Icon(
                                            imageVector = Icons.Rounded.Star,
                                            contentDescription = str(R.string.cd_favorite),
                                            tint = AvpColors.FavoriteGold,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    ChannelStatusBadge(
                                        isDead = isDead,
                                        isHidden = isHidden,
                                        isAlive = channel.streamUrl in aliveChannelUrls,
                                        compact = true
                                    )
                                }
                            }

                            Column {
                                Text(
                                    text = channelLabel(channel, numbers),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (channel.category.isNotBlank()) {
                                    Text(
                                        text = channel.category,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AvpColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp, end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f).fillMaxHeight()
            ) {
            itemsIndexed(
                items = visibleChannels,
                key = { _, ch -> ch.id },
                contentType = { _, _ -> "iptv_channel" }
            ) { index, channel ->
                val isFav = channel.streamUrl in favoriteUris
                val isTopPinned = channel.streamUrl in pinnedChannels
                val isDead = channel.streamUrl in deadChannelUrls
                val isHidden = channel.streamUrl in hiddenChannels
                Surface(
                    onClick = { onPlayChannel(channel, visibleChannels, index) },
                    onLongClick = { onLongClickChannel(channel) },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.014f),
                    colors = iptvCardColors(isTopPinned),
                    border = iptvCardBorder(isTopPinned),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (index == restoreIdx) Modifier.focusRequester(restoreFocusRequester) else Modifier)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChannelLogoBadge(
                            logoUrl = channel.logoUrl,
                            isDead = isDead,
                            size = 40.dp
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = channelLabel(channel, numbers),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (channel.category.isNotBlank()) {
                                Text(
                                    text = channel.category,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AvpColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (isHidden) {
                            ChannelStatusBadge(isDead = false, isHidden = true)
                            Spacer(Modifier.width(8.dp))
                        }

                        if (isTopPinned) {
                            Icon(
                                imageVector = Icons.Rounded.PushPin,
                                contentDescription = str(R.string.pinned_to_top),
                                tint = AvpColors.PrimaryGlow,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                        }

                        if (isFav) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = str(R.string.cd_favorite),
                                tint = AvpColors.FavoriteGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                        }

                        ChannelStatusBadge(
                            isDead = isDead,
                            isAlive = channel.streamUrl in aliveChannelUrls
                        )
                    }
                }
            }
        }

        }

        if (visibleChannels.size >= 12 && letterIndexMap.size >= 3) {
            AvpAlphabetRail(
                letterIndexMap = letterIndexMap,
                onJumpToLetter = { _, targetIdx ->
                    scope.launch {
                        if (isGridView) gridState.scrollToItem(targetIdx)
                        else listState.scrollToItem(targetIdx)
                    }
                }
            )
        }
    }
    }
}

@Composable
private fun ChannelLogoBadge(
    logoUrl: String,
    isDead: Boolean,
    size: Dp
) {
    val context = LocalContext.current
    var bitmap by remember(logoUrl) { mutableStateOf(ChannelLogoCache.getFromMemory(logoUrl)) }

    LaunchedEffect(logoUrl) {
        if (bitmap == null && logoUrl.isNotBlank()) {
            // Brief settle delay prevents spawning/cancelling dozens of logo loads during fast D-pad scroll
            delay(80)
            bitmap = ChannelLogoCache.load(context, logoUrl)
        }
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    bitmap != null -> Color(0xFF1C2436)
                    isDead -> AvpColors.Danger.copy(alpha = 0.16f)
                    else -> AvpColors.Secondary.copy(alpha = 0.14f)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.LiveTv,
                contentDescription = null,
                tint = if (isDead) AvpColors.Danger else AvpColors.Secondary,
                modifier = Modifier.size(size * 0.54f)
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CategoryFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(999.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) AvpColors.Primary.copy(alpha = 0.28f) else AvpColors.SurfaceElevated,
            focusedContainerColor = AvpColors.Primary,
            contentColor = if (selected) AvpColors.PrimaryGlow else AvpColors.TextSecondary,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (selected) Border(BorderStroke(1.dp, AvpColors.Primary)) else Border.None,
            focusedBorder = Border(BorderStroke(2.dp, Color.White))
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun AddM3uDialog(
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit
) {
    var url by remember { mutableStateOf("") }

    AvpDialogContainer(width = 500.dp, verticalSpacing = 14.dp, onDismiss = onDismiss) {
        Text(str(R.string.add_custom_m3u), style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)
        AvpTextField(url, { url = it }, str(R.string.field_m3u_url))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            AvpDialogButton(label = str(R.string.action_cancel), onClick = onDismiss)
            Spacer(Modifier.width(10.dp))
            AvpDialogButton(
                label = str(R.string.action_import),
                primary = true,
                onClick = {
                    val trimmed = url.trim()
                    val parsed = runCatching { android.net.Uri.parse(trimmed) }.getOrNull()
                    if (parsed?.scheme?.lowercase() in setOf("http", "https") && !parsed?.host.isNullOrBlank()) {
                        onAdd(trimmed)
                    }
                }
            )
        }
    }
}

@Composable
private fun ChannelContextDialog(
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
    onEdit: (() -> Unit)? = null,
    onToggleHide: (() -> Unit)? = null
) {
    AvpContextDialog(title = title, width = 440.dp, onDismiss = onDismiss) { firstFocus ->
        AvpDialogActionRow(
            icon = Icons.Rounded.PushPin,
            label = pinLabel,
            tint = if (isPinnedTop) AvpColors.PrimaryGlow else AvpColors.TextPrimary,
            modifier = Modifier.focusRequester(firstFocus),
            onClick = onTogglePinTop
        )
        AvpDialogActionRow(
            icon = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            label = favoriteLabel,
            tint = if (isFavorite) AvpColors.FavoriteGold else AvpColors.TextPrimary,
            onClick = onToggleFavorite
        )
        if (onEdit != null) AvpDialogActionRow(Icons.Rounded.LiveTv, "Number & health", onClick = onEdit)
        if (hideLabel != null && onToggleHide != null) {
            AvpDialogActionRow(
                icon = if (isHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                label = hideLabel,
                tint = if (isHidden) AvpColors.Secondary else AvpColors.TextSecondary,
                danger = !isHidden,
                onClick = onToggleHide
            )
        }
    }
}
