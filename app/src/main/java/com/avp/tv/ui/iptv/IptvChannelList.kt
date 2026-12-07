package com.avp.tv.ui.iptv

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
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Star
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
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.iptv.ChannelLogoCache
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.data.iptv.IptvCountryGroup
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun CountryChannelList(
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
                        label = "All (${baseUnfilteredChannels.size})",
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
                    text = if (searchQuery.isNotBlank()) "No channels match \"$searchQuery\""
                    else "No channels in ${selectedCategory ?: "this country"}",
                    style = MaterialTheme.typography.titleMedium,
                    color = AvpColors.TextSecondary
                )
            }
            return@Column
        }

        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
        if (isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 220.dp),
                state = gridState,
                contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp, end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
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
                            .height(112.dp)
                            .then(if (index == restoreIdx) Modifier.focusRequester(restoreFocusRequester) else Modifier)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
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
                                    size = 38.dp
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isTopPinned) {
                                        Icon(
                                            imageVector = Icons.Rounded.PushPin,
                                            contentDescription = "Pinned",
                                            tint = AvpColors.PrimaryGlow,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    if (isFav) {
                                        Icon(
                                            imageVector = Icons.Rounded.Star,
                                            contentDescription = "Favorite",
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
                                                isHidden -> "HIDDEN"
                                                isDead -> "OFFLINE"
                                                else -> "LIVE"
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
                                Text("HIDDEN", style = MaterialTheme.typography.labelSmall, color = AvpColors.TextSecondary)
                            }
                            Spacer(Modifier.width(8.dp))
                        }

                        if (isTopPinned) {
                            Icon(
                                imageVector = Icons.Rounded.PushPin,
                                contentDescription = "Pinned to Top",
                                tint = AvpColors.PrimaryGlow,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                        }

                        if (isFav) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = "Favorite",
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
internal fun ChannelLogoBadge(
    logoUrl: String,
    isDead: Boolean,
    size: Dp
) {
    val context = LocalContext.current
    var bitmap by remember(logoUrl) { mutableStateOf(ChannelLogoCache.getFromMemory(logoUrl)) }

    LaunchedEffect(logoUrl) {
        if (bitmap == null && logoUrl.isNotBlank()) {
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
