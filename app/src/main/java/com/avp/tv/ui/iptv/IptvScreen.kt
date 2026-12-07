package com.avp.tv.ui.iptv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.NetworkCheck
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.ui.IptvUiState
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    var showSearchBar by remember { mutableStateOf(false) }
    var showAddM3uDialog by remember { mutableStateOf(false) }
    var contextChannel by remember { mutableStateOf<IptvChannel?>(null) }
    var contextCountry by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = activeGroup != null) {
        onSelectCountry(null, null)
        showSearchBar = false
    }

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
                    contentDescription = "All Countries",
                    onClick = {
                        onSelectCountry(null, null)
                        showSearchBar = false
                    }
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = activeGroup?.country ?: "Live IPTV",
                    style = MaterialTheme.typography.displaySmall,
                    color = AvpColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val updatedHint = when {
                    state.isBackgroundUpdating -> "Auto-updating..."
                    state.lastUpdatedMs > 0L -> {
                        val ageHours = ((System.currentTimeMillis() - state.lastUpdatedMs) / 3_600_000L).coerceAtLeast(0L)
                        if (ageHours == 0L) "Auto-updated recently" else "Auto-updated ${ageHours}h ago"
                    }
                    else -> "Auto-updates every 12h"
                }
                val subtitle = if (activeGroup != null) {
                    "${activeGroup.channels.size} channels  •  Hold OK to pin channel  •  $updatedHint"
                } else if (state.countries.isNotEmpty()) {
                    "${state.countries.size} countries  •  ${state.totalChannels} streams  •  Hold OK to pin country  •  $updatedHint"
                } else {
                    "Free-to-air & public online TV streams organized by country"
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
                        "Checking ${state.streamCheckCheckedCount}/${state.streamCheckTotalCount}"
                    } else {
                        "Check Streams"
                    },
                    tint = if (state.isCheckingStreams) AvpColors.Secondary else AvpColors.TextPrimary,
                    onClick = onCheckCountryStreams
                )
                if (offlineVisibleCount > 0 && !state.isCheckingStreams) {
                    IptvTextPill(
                        icon = Icons.Rounded.VisibilityOff,
                        label = "Hide Offline ($offlineVisibleCount)",
                        tint = AvpColors.Danger,
                        onClick = onHideOfflineChannels
                    )
                }
                if (hiddenInCountryCount > 0 || state.showHiddenChannels) {
                    IptvTextPill(
                        icon = if (state.showHiddenChannels) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        label = if (state.showHiddenChannels) "Showing Hidden" else "Hidden ($hiddenInCountryCount)",
                        tint = if (state.showHiddenChannels) AvpColors.Secondary else AvpColors.TextSecondary,
                        onClick = onToggleShowHiddenChannels
                    )
                    if (state.showHiddenChannels && hiddenChannels.isNotEmpty()) {
                        IptvTextPill(
                            icon = Icons.Rounded.Refresh,
                            label = "Unhide All",
                            tint = AvpColors.Primary,
                            onClick = onUnhideAllChannels
                        )
                    }
                }
                val isCountryPinned = "iptv-country://${activeGroup.country}" in favoriteUris
                IptvTextPill(
                    icon = if (isCountryPinned) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    label = if (isCountryPinned) "Pinned" else "Pin Country",
                    tint = if (isCountryPinned) AvpColors.FavoriteGold else AvpColors.TextPrimary,
                    onClick = { onToggleFavoriteCountry(activeGroup.country) }
                )
                IptvIconPill(
                    icon = if (channelGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                    contentDescription = if (channelGridView) "List View" else "Grid View",
                    tint = if (channelGridView) AvpColors.Primary else AvpColors.TextPrimary,
                    onClick = onToggleChannelGridView
                )
            }

            IptvIconPill(
                icon = Icons.Rounded.Search,
                contentDescription = "Search",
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
                    label = "Add M3U",
                    onClick = { showAddM3uDialog = true }
                )
            }

            IptvIconPill(
                icon = Icons.Rounded.Refresh,
                contentDescription = "Refresh",
                onClick = onRefresh
            )
        }

        AnimatedVisibility(visible = showSearchBar) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onUpdateSearch,
                placeholder = {
                    Text(
                        if (activeGroup != null) "Filter channels in ${activeGroup.country}..."
                        else "Search countries or channels...",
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
                            Text("Loading worldwide free-to-air IPTV directory...", color = AvpColors.TextSecondary)
                        }
                    }
                }

                state.errorMessage != null && state.countries.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Could not load IPTV directory", style = MaterialTheme.typography.titleLarge, color = AvpColors.Danger)
                            Text(state.errorMessage, style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
                            IptvTextPill(icon = Icons.Rounded.Refresh, label = "Retry", onClick = onRefresh)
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
                                        ch.country.contains(query, ignoreCase = true) ||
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
                                    text = "No channels or countries match \"$query\"",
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
                                item {
                                    Text(
                                        text = "${globalResults.size}${if (globalResults.size == 120) "+" else ""} matching channels across all countries",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = AvpColors.Secondary,
                                        modifier = Modifier.padding(bottom = 6.dp)
                                    )
                                }
                                itemsIndexed(
                                    items = globalResults,
                                    key = { _, ch -> "global_${ch.id}" }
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
                                                    contentDescription = "Favorite",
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
                                                    text = if (isDead) "OFFLINE" else "LIVE",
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
                        else state.countries.filter { it.country.contains(query, ignoreCase = true) }
                        if (pinnedCountries.isEmpty()) base
                        else base.sortedByDescending { it.country in pinnedCountries }
                    }
                    val gridState = rememberLazyGridState()
                    val restoreCountryFocus = remember { FocusRequester() }
                    val restoreGridIdx = state.savedCountryGridIndex.coerceIn(0, (filteredCountries.size - 1).coerceAtLeast(0))

                    LaunchedEffect(filteredCountries.size, state.savedCountryGridIndex) {
                        if (filteredCountries.isNotEmpty() && query.isEmpty()) {
                            gridState.scrollToItem(restoreGridIdx)
                            delay(40)
                            runCatching { restoreCountryFocus.requestFocus() }
                        }
                    }

                    if (filteredCountries.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "No countries match \"$query\"",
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
                                    val ch = g.country.trimStart().firstOrNull()?.uppercaseChar() ?: '#'
                                    val letter = if (ch in 'A'..'Z') ch else '#'
                                    if (!map.containsKey(letter)) map[letter] = idx
                                }
                            }
                            // Fallback pass: only if a letter exists exclusively among pinned countries
                            filteredCountries.forEachIndexed { idx, g ->
                                val ch = g.country.trimStart().firstOrNull()?.uppercaseChar() ?: '#'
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
            pinLabel = if (isPinnedTop) "Unpin Channel from Top" else "Pin Channel to Top",
            isPinnedTop = isPinnedTop,
            favoriteLabel = if (isFav) "Remove Channel from Favorites" else "Add Channel to Favorites",
            isFavorite = isFav,
            hideLabel = if (isHidden) "Unhide Channel" else "Hide Channel",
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
            pinLabel = if (isPinnedTop) "Unpin Country from Top" else "Pin Country to Top",
            isPinnedTop = isPinnedTop,
            favoriteLabel = if (isFav) "Remove Country from Favorites" else "Add Country to Favorites",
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
