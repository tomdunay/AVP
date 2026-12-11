package com.avp.tv.ui.iptv

import com.avp.tv.i18n.str
import com.avp.tv.R
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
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
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val IPTV_ALPHABET = listOf('#') + ('A'..'Z').toList()

@OptIn(ExperimentalTvMaterial3Api::class)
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
    onUpdateSearch: (String) -> Unit,
    onRefresh: () -> Unit,
    onAddCustomM3uUrl: (String) -> Unit
) {
    val activeGroup = state.activeCountryGroup
    var showSearchBar by remember { mutableStateOf(state.searchQuery.isNotEmpty()) }
    var showAddM3uDialog by remember { mutableStateOf(false) }
    var contextChannel by remember { mutableStateOf<IptvChannel?>(null) }
    var contextCountry by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(horizontal = 28.dp, vertical = 20.dp)
    ) {
        // --- Header ---
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (activeGroup != null) {
                IptvIconPill(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = str(R.string.all_countries),
                    onClick = {
                        onSelectCountry(null, null)
                        showSearchBar = false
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
                IptvTextPill(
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
                    IptvTextPill(
                        icon = Icons.Rounded.VisibilityOff,
                        label = str(R.string.hide_offline_count, offlineVisibleCount),
                        tint = AvpColors.Danger,
                        onClick = onHideOfflineChannels
                    )
                }
                if (hiddenInCountryCount > 0 || state.showHiddenChannels) {
                    IptvTextPill(
                        icon = if (state.showHiddenChannels) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        label = if (state.showHiddenChannels) str(R.string.showing_hidden) else str(R.string.hidden_count, hiddenInCountryCount),
                        tint = if (state.showHiddenChannels) AvpColors.Secondary else AvpColors.TextSecondary,
                        onClick = onToggleShowHiddenChannels
                    )
                    if (state.showHiddenChannels && hiddenChannels.isNotEmpty()) {
                        IptvTextPill(
                            icon = Icons.Rounded.Refresh,
                            label = str(R.string.unhide_all),
                            tint = AvpColors.Primary,
                            onClick = onUnhideAllChannels
                        )
                    }
                }
                val isCountryPinned = "iptv-country://${activeGroup.country}" in favoriteUris
                IptvTextPill(
                    icon = if (isCountryPinned) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    label = if (isCountryPinned) str(R.string.pinned) else str(R.string.pin_country),
                    tint = if (isCountryPinned) AvpColors.FavoriteGold else AvpColors.TextPrimary,
                    onClick = { onToggleFavoriteCountry(activeGroup.country) }
                )
                IptvIconPill(
                    icon = if (channelGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                    contentDescription = if (channelGridView) str(R.string.list_view) else str(R.string.view_mode_grid),
                    tint = if (channelGridView) AvpColors.Primary else AvpColors.TextPrimary,
                    onClick = onToggleChannelGridView
                )
            }

            IptvIconPill(
                icon = Icons.Rounded.Search,
                contentDescription = str(R.string.cd_search),
                tint = if (showSearchBar || state.searchQuery.isNotEmpty()) AvpColors.Primary else AvpColors.TextPrimary,
                onClick = {
                    showSearchBar = !showSearchBar
                    if (!showSearchBar && state.searchQuery.isNotEmpty()) {
                        onUpdateSearch("")
                    }
                }
            )

            if (activeGroup == null) {
                IptvTextPill(
                    icon = Icons.Rounded.Add,
                    label = str(R.string.add_m3u),
                    onClick = { showAddM3uDialog = true }
                )
            }

            IptvIconPill(
                icon = Icons.Rounded.Refresh,
                contentDescription = str(R.string.cd_refresh),
                onClick = onRefresh
            )
        }

        AnimatedVisibility(visible = showSearchBar) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onUpdateSearch,
                placeholder = {
                    Text(
                        if (activeGroup != null) str(R.string.filter_channels_in, IptvSource.displayName(activeGroup.country))
                        else str(R.string.search_countries_channels),
                        color = AvpColors.TextMuted
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AvpColors.Primary,
                    unfocusedBorderColor = AvpColors.Divider,
                    focusedTextColor = AvpColors.TextPrimary,
                    unfocusedTextColor = AvpColors.TextPrimary,
                    cursorColor = AvpColors.Primary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            )
        }

        Spacer(Modifier.height(14.dp))

        // --- Body ---
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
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
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(str(R.string.could_not_load_iptv), style = MaterialTheme.typography.titleLarge, color = AvpColors.Danger)
                            Text(state.errorMessage, style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
                            IptvTextPill(icon = Icons.Rounded.Refresh, label = str(R.string.action_retry), onClick = onRefresh)
                        }
                    }
                }

                activeGroup != null -> {
                    CountryChannelList(
                        group = activeGroup,
                        isGridView = channelGridView,
                        selectedCategory = state.activeSelectedCategory,
                        onSelectCategory = onSelectCategory,
                        savedChannelIndex = state.activeSavedChannelIndex,
                        searchQuery = state.searchQuery,
                        favoriteUris = favoriteUris,
                        pinnedChannels = pinnedChannels,
                        hiddenChannels = hiddenChannels,
                        showHiddenChannels = state.showHiddenChannels,
                        deadChannelUrls = state.deadChannelUrls,
                        onPlayChannel = { ch, list, idx -> onPlayChannel(ch, list, idx) },
                        onLongClickChannel = { ch -> contextChannel = ch }
                    )
                }

                else -> {
                    val query = state.searchQuery.trim()
                    if (query.length >= 2) {
                        // Global IPTV Search across ALL countries & channels!
                        val globalResults = remember(state.countries, query, hiddenChannels) {
                            val matches = ArrayList<IptvChannel>(120)
                            for (grp in state.countries) {
                                for (ch in grp.channels) {
                                    if (ch.streamUrl in hiddenChannels) continue
                                    if (ch.name.contains(query, ignoreCase = true) ||
                                        IptvSource.displayName(ch.country).contains(query, ignoreCase = true) ||
                                        ch.category.contains(query, ignoreCase = true)
                                    ) {
                                        matches.add(ch)
                                        if (matches.size >= 120) break
                                    }
                                }
                                if (matches.size >= 120) break
                            }
                            matches
                        }
                        if (globalResults.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = str(R.string.no_channels_countries_match, query),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = AvpColors.TextSecondary
                                )
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                item(key = "global_header", contentType = "header") {
                                    Text(
                                        text = str(R.string.matching_channels_all, "${globalResults.size}${if (globalResults.size == 120) "+" else ""}"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = AvpColors.Secondary,
                                        modifier = Modifier.padding(bottom = 6.dp)
                                    )
                                }
                                itemsIndexed(
                                    items = globalResults,
                                    key = { _, ch -> "global_${ch.id}" },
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
                                                    text = channel.name,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = buildString {
                                                        append(IptvSource.displayName(channel.country))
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
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(
                                                        if (isDead) AvpColors.Danger.copy(alpha = 0.2f)
                                                        else AvpColors.Secondary.copy(alpha = 0.16f)
                                                    )
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                            ) {
                                                Text(
                                                    text = if (isDead) str(R.string.badge_offline) else str(R.string.badge_live),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (isDead) AvpColors.Danger else AvpColors.Secondary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                    val filteredCountries = remember(state.countries, query, pinnedCountries) {
                        val base = if (query.isEmpty()) state.countries
                        else state.countries.filter { IptvSource.displayName(it.country).contains(query, ignoreCase = true) }
                        if (pinnedCountries.isEmpty()) base
                        else base.sortedByDescending { it.country in pinnedCountries }
                    }
                    val gridState = rememberLazyGridState()
                    val restoreCountryFocus = remember { FocusRequester() }
                    val restoreGridIdx = state.savedCountryGridIndex.coerceIn(0, (filteredCountries.size - 1).coerceAtLeast(0))

                    LaunchedEffect(state.source, filteredCountries.size, state.savedCountryGridIndex, showSearchBar) {
                        if (filteredCountries.isNotEmpty() && query.isEmpty() && !showSearchBar) {
                            gridState.scrollToItem(restoreGridIdx)
                            delay(40)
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
                            val map = LinkedHashMap<Char, Int>()
                            // First pass: map letters to the normal (unpinned) alphabetical list
                            filteredCountries.forEachIndexed { idx, g ->
                                if (g.country !in pinnedCountries) {
                                    val ch = IptvSource.displayName(g.country).trimStart().firstOrNull()?.uppercaseChar() ?: '#'
                                    val letter = if (ch in 'A'..'Z') ch else '#'
                                    if (!map.containsKey(letter)) map[letter] = idx
                                }
                            }
                            // Fallback pass: only if a letter exists exclusively among pinned countries
                            filteredCountries.forEachIndexed { idx, g ->
                                val ch = IptvSource.displayName(g.country).trimStart().firstOrNull()?.uppercaseChar() ?: '#'
                                val letter = if (ch in 'A'..'Z') ch else '#'
                                if (!map.containsKey(letter)) map[letter] = idx
                            }
                            map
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
                                            showSearchBar = false
                                            onSelectCountry(group.country, idx)
                                        },
                                        onLongClick = { contextCountry = group.country }
                                    )
                                }
                            }

                            if (filteredCountries.size >= 12 && countryLetterMap.size >= 3) {
                                IptvAlphabetRail(
                                    letterIndexMap = countryLetterMap,
                                    onJump = { targetIdx ->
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
            title = channel.name,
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
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isPinnedToTop) AvpColors.SurfaceElevated.copy(alpha = 0.92f) else AvpColors.Surface.copy(alpha = 0.88f),
            focusedContainerColor = AvpColors.SurfaceFocused,
            contentColor = AvpColors.TextPrimary,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (isPinnedToTop) Border(BorderStroke(1.dp, AvpColors.Primary.copy(alpha = 0.45f))) else Border.None,
            focusedBorder = Border(BorderStroke(2.dp, AvpColors.PrimaryGlow))
        ),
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
    group: IptvCountryGroup,
    isGridView: Boolean,
    selectedCategory: String?,
    onSelectCategory: (String?) -> Unit,
    savedChannelIndex: Int,
    searchQuery: String,
    favoriteUris: Set<String>,
    pinnedChannels: Set<String>,
    hiddenChannels: Set<String>,
    showHiddenChannels: Boolean,
    deadChannelUrls: Set<String>,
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

    val visibleChannels = remember(baseUnfilteredChannels, searchQuery, selectedCategory, pinnedChannels, deadChannelUrls) {
        val q = searchQuery.trim()
        val byCat = if (selectedCategory == null) baseUnfilteredChannels
        else baseUnfilteredChannels.filter { it.category.equals(selectedCategory, ignoreCase = true) }
        val filtered = if (q.isEmpty()) byCat
        else byCat.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.category.contains(q, ignoreCase = true)
        }
        filtered.sortedWith(
            compareByDescending<IptvChannel> { it.streamUrl in pinnedChannels }
                .thenBy { it.streamUrl in deadChannelUrls }
        )
    }

    val restoreIdx = savedChannelIndex.coerceIn(0, (visibleChannels.size - 1).coerceAtLeast(0))

    // Restore exact channel scroll & D-pad focus when returning from a live stream!
    LaunchedEffect(group.country, savedChannelIndex, isGridView, visibleChannels.isNotEmpty()) {
        if (visibleChannels.isNotEmpty() && searchQuery.isBlank()) {
            if (isGridView) {
                gridState.scrollToItem(restoreIdx)
            } else {
                listState.scrollToItem(restoreIdx)
            }
            delay(40)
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
        val map = LinkedHashMap<Char, Int>()
        // First pass: map letters to the normal (unpinned) alphabetical list
        visibleChannels.forEachIndexed { idx, ch ->
            if (ch.streamUrl !in pinnedChannels && !map.containsKey(ch.firstLetter)) {
                map[ch.firstLetter] = idx
            }
        }
        // Fallback pass: only if a letter exists exclusively among pinned channels
        visibleChannels.forEachIndexed { idx, ch ->
            if (!map.containsKey(ch.firstLetter)) {
                map[ch.firstLetter] = idx
            }
        }
        map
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
                    text = if (searchQuery.isNotBlank()) str(R.string.no_channels_match, searchQuery)
                    else str(R.string.no_channels_in, selectedCategory ?: str(R.string.this_country)),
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
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (isTopPinned) AvpColors.SurfaceElevated.copy(alpha = 0.92f) else AvpColors.Surface.copy(alpha = 0.88f),
                            focusedContainerColor = AvpColors.SurfaceFocused,
                            contentColor = AvpColors.TextPrimary,
                            focusedContentColor = Color.White
                        ),
                        border = ClickableSurfaceDefaults.border(
                            border = if (isTopPinned) Border(BorderStroke(1.dp, AvpColors.Primary.copy(alpha = 0.45f))) else Border.None,
                            focusedBorder = Border(BorderStroke(2.dp, AvpColors.PrimaryGlow))
                        ),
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
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(
                                                when {
                                                    isHidden -> AvpColors.TextMuted.copy(alpha = 0.22f)
                                                    isDead -> AvpColors.Danger.copy(alpha = 0.2f)
                                                    else -> AvpColors.Secondary.copy(alpha = 0.16f)
                                                }
                                            )
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = when {
                                                isHidden -> str(R.string.badge_hidden)
                                                isDead -> str(R.string.badge_offline)
                                                else -> str(R.string.badge_live)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when {
                                                isHidden -> AvpColors.TextSecondary
                                                isDead -> AvpColors.Danger
                                                else -> AvpColors.Secondary
                                            }
                                        )
                                    }
                                }
                            }

                            Column {
                                Text(
                                    text = channel.name,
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
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isTopPinned) AvpColors.SurfaceElevated.copy(alpha = 0.92f) else AvpColors.Surface.copy(alpha = 0.88f),
                        focusedContainerColor = AvpColors.SurfaceFocused,
                        contentColor = AvpColors.TextPrimary,
                        focusedContentColor = Color.White
                    ),
                    border = ClickableSurfaceDefaults.border(
                        border = if (isTopPinned) Border(BorderStroke(1.dp, AvpColors.Primary.copy(alpha = 0.45f))) else Border.None,
                        focusedBorder = Border(BorderStroke(2.dp, AvpColors.PrimaryGlow))
                    ),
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
                                text = channel.name,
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
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(AvpColors.TextMuted.copy(alpha = 0.22f))
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(str(R.string.badge_hidden), style = MaterialTheme.typography.labelSmall, color = AvpColors.TextSecondary)
                            }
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

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (isDead) AvpColors.Danger.copy(alpha = 0.2f)
                                    else AvpColors.Secondary.copy(alpha = 0.16f)
                                )
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = if (isDead) str(R.string.badge_offline) else str(R.string.badge_live),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isDead) AvpColors.Danger else AvpColors.Secondary
                            )
                        }
                    }
                }
            }
        }

        }

        if (visibleChannels.size >= 12 && letterIndexMap.size >= 3) {
            IptvAlphabetRail(
                letterIndexMap = letterIndexMap,
                onJump = { targetIdx ->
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

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun IptvAlphabetRail(
    letterIndexMap: Map<Char, Int>,
    onJump: (Int) -> Unit
) {
    val activeLetters = remember(letterIndexMap) { IPTV_ALPHABET.filter { letterIndexMap.containsKey(it) } }
    LazyColumn(
        modifier = Modifier
            .width(34.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(10.dp))
            .background(AvpColors.Surface.copy(alpha = 0.7f))
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        itemsIndexed(activeLetters, key = { _, ch -> ch }) { _, letter ->
            val targetIdx = letterIndexMap[letter] ?: 0
            Surface(
                onClick = { onJump(targetIdx) },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = Color.Transparent,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = AvpColors.TextSecondary,
                    focusedContentColor = Color.White
                ),
                modifier = Modifier
                    .size(26.dp)
                    .onFocusChanged { if (it.isFocused) onJump(targetIdx) }
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(letter.toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun IptvIconPill(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = AvpColors.TextPrimary,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AvpColors.SurfaceElevated,
            focusedContainerColor = AvpColors.Primary,
            contentColor = tint,
            focusedContentColor = Color.White
        ),
        modifier = Modifier.size(40.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun IptvTextPill(
    icon: ImageVector,
    label: String,
    tint: Color = AvpColors.TextPrimary,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AvpColors.SurfaceElevated,
            focusedContainerColor = AvpColors.Primary,
            contentColor = tint,
            focusedContentColor = Color.White
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AddM3uDialog(
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit
) {
    var url by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(500.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(str(R.string.add_custom_m3u), style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(str(R.string.field_m3u_url)) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AvpColors.Primary,
                    unfocusedBorderColor = AvpColors.Divider,
                    focusedTextColor = AvpColors.TextPrimary,
                    unfocusedTextColor = AvpColors.TextPrimary,
                    cursorColor = AvpColors.Primary
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Surface(
                    onClick = onDismiss,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.Surface,
                        focusedContainerColor = AvpColors.Primary,
                        contentColor = AvpColors.TextPrimary,
                        focusedContentColor = Color.White
                    )
                ) {
                    Text(str(R.string.action_cancel), modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
                Spacer(Modifier.width(10.dp))
                Surface(
                    onClick = {
                        val trimmed = url.trim()
                        val parsed = runCatching { android.net.Uri.parse(trimmed) }.getOrNull()
                        if (parsed?.scheme?.lowercase() in setOf("http", "https") && !parsed?.host.isNullOrBlank()) {
                            onAdd(trimmed)
                        }
                    },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.Primary,
                        focusedContainerColor = AvpColors.PrimaryGlow,
                        contentColor = Color(0xFF061124),
                        focusedContentColor = Color.White
                    )
                ) {
                    Text(str(R.string.action_import), modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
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
    onToggleHide: (() -> Unit)? = null
) {
    var hasSeenFreshKeyDown by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(440.dp)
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
                                if (native.repeatCount == 0) hasSeenFreshKeyDown = true
                                else if (!hasSeenFreshKeyDown) return@onPreviewKeyEvent true
                            }
                            android.view.KeyEvent.ACTION_UP -> {
                                if (!hasSeenFreshKeyDown) return@onPreviewKeyEvent true
                            }
                        }
                    }
                    false
                }
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary, maxLines = 2)
            Spacer(Modifier.height(2.dp))

            Surface(
                onClick = onTogglePinTop,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.Surface,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = if (isPinnedTop) AvpColors.PrimaryGlow else AvpColors.TextPrimary,
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(firstFocus)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = pinLabel,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }

            Surface(
                onClick = onToggleFavorite,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.Surface,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = if (isFavorite) AvpColors.FavoriteGold else AvpColors.TextPrimary,
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = favoriteLabel,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }

            if (hideLabel != null && onToggleHide != null) {
                Surface(
                    onClick = onToggleHide,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.Surface,
                        focusedContainerColor = AvpColors.Danger,
                        contentColor = if (isHidden) AvpColors.Secondary else AvpColors.TextSecondary,
                        focusedContentColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (isHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = hideLabel,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }
    }
}
