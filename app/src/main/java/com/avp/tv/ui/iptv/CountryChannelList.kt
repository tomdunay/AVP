package com.avp.tv.ui.iptv

import com.avp.tv.ui.modern.previewed
import androidx.compose.foundation.shape.CircleShape
import com.avp.tv.ui.modern.SourceColors
import androidx.compose.ui.graphics.FilterQuality
import com.avp.tv.ui.theme.LocalModernUi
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
import androidx.compose.runtime.snapshotFlow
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
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.iptv.ChannelLogoCache
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.data.iptv.IptvCountryGroup
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpAlphabetRail
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun CountryChannelList(
    numbers: Map<String, Int>,
    group: IptvCountryGroup,
    isGridView: Boolean,
    selectedCategory: String?,
    onSelectCategory: (String?) -> Unit,
    savedChannelIndex: Int,
    savedChannelUrl: String?,
    favoriteUris: Set<String>,
    pinnedChannels: Set<String>,
    channelRanks: Map<String, Int> = emptyMap(),
    hiddenChannels: Set<String>,
    showHiddenChannels: Boolean,
    deadChannelUrls: Set<String>,
    aliveChannelUrls: Set<String>,
    slowChannelUrls: Set<String>,
    onPlayChannel: (IptvChannel, List<IptvChannel>, Int) -> Unit,
    onLongClickChannel: (IptvChannel) -> Unit
) {
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val restoreFocusRequester = remember { FocusRequester() }

    suspend fun scrollTo(index: Int) {
        if (isGridView) gridState.scrollToItem(index) else listState.scrollToItem(index)
    }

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

    val visibleChannels = remember(baseUnfilteredChannels, selectedCategory, pinnedChannels, channelRanks, deadChannelUrls) {
        val byCat = if (selectedCategory == null) baseUnfilteredChannels
        else baseUnfilteredChannels.filter { it.category.equals(selectedCategory, ignoreCase = true) }
        byCat.sortedWith(
            compareByDescending<IptvChannel> { it.streamUrl in pinnedChannels }
                .thenBy { it.streamUrl in deadChannelUrls }
                .thenBy { channelRanks[it.streamUrl] ?: Int.MAX_VALUE }
        )
    }

    val restoreIdx = remember(visibleChannels, savedChannelIndex, savedChannelUrl) {
        visibleChannels.indexOfFirst { it.streamUrl == savedChannelUrl }.takeIf { it >= 0 }
            ?: savedChannelIndex.coerceIn(0, (visibleChannels.size - 1).coerceAtLeast(0))
    }

    // Restore exact channel scroll & D-pad focus when returning from a live stream!
    LaunchedEffect(group.country, savedChannelIndex, savedChannelUrl, isGridView, visibleChannels.isNotEmpty()) {
        if (visibleChannels.isNotEmpty()) {
            scrollTo(restoreIdx)
            snapshotFlow {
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
                scrollTo(0)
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

    val letterIndexMap = remember(visibleChannels, pinnedChannels, channelRanks) {
        buildPinnedAwareLetterMap(
            items = visibleChannels,
            isPinned = { it.streamUrl in pinnedChannels || it.streamUrl in channelRanks },
            firstLetter = { it.firstLetter }
        )
    }

    val stripe = if (LocalModernUi.current) remember(group.country) { SourceColors.of(group.country) } else null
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
                                .previewed(channel.streamUrl.takeIf { !isDead })
                        ) {
                            if (stripe != null) Box(Modifier.fillMaxWidth().height(4.dp).background(stripe))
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
                                            isSlow = channel.streamUrl in slowChannelUrls,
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
                                .previewed(channel.streamUrl.takeIf { !isDead })
                        ) {
                            if (stripe != null) Box(Modifier.align(Alignment.CenterStart).width(4.dp).height(64.dp).background(stripe))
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
                                    isAlive = channel.streamUrl in aliveChannelUrls,
                                    isSlow = channel.streamUrl in slowChannelUrls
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
                        scope.launch { scrollTo(targetIdx) }
                    }
                )
            }
        }
    }
}

@Composable
internal fun ChannelStatusBadge(
    isDead: Boolean,
    isHidden: Boolean = false,
    isAlive: Boolean = false,
    isSlow: Boolean = false,
    compact: Boolean = false
) {
    // "Unknown" on every channel says nothing.
    val modern = LocalModernUi.current
    if (modern && !isDead && !isHidden && !isAlive) return
    if (modern && !isHidden) {
        val color = if (isDead) AvpColors.Danger else if (isSlow) SourceColors.Slow else SourceColors.Works
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(if (compact) 8.dp else 10.dp).background(color, CircleShape))
            Text(str(if (isDead) R.string.status_offline else if (isSlow) R.string.status_slow else R.string.status_works),
                style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium)
        }
        return
    }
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
                // Smooths logos that are drawn much smaller than they are.
                filterQuality = FilterQuality.Medium,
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
