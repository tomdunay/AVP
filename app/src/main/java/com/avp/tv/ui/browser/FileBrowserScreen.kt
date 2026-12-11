package com.avp.tv.ui.browser

import com.avp.tv.i18n.str
import com.avp.tv.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.ViewMode
import com.avp.tv.ui.BrowserUiState
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val ALPHABET = listOf('#') + ('A'..'Z').toList()

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FileBrowserScreen(
    state: BrowserUiState,
    favoriteUris: Set<String>,
    watchHistoryMap: Map<String, WatchHistoryEntity>,
    showAlphabetOverlay: Boolean,
    onNavigateUp: () -> Unit,
    onNavigateToBreadcrumb: (Int) -> Unit,
    onOpenDirectory: (NetworkFileItem, Int) -> Unit,
    onPlayVideo: (NetworkFileItem, Boolean) -> Unit,
    onTogglePinCurrentFolder: () -> Unit,
    onToggleFavoriteItem: (NetworkFileItem) -> Unit,
    onMarkWatched: (NetworkFileItem, Boolean) -> Unit,
    onDeleteItem: (NetworkFileItem) -> Unit,
    onCycleSortOrder: () -> Unit,
    onToggleViewMode: () -> Unit,
    onRefresh: () -> Unit,
    onSearchQueryChange: (String) -> Unit
) {
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    var showSearchBar by remember { mutableStateOf(state.searchQuery.isNotEmpty()) }
    var hideWatched by remember { mutableStateOf(false) }
    var contextItem by remember { mutableStateOf<NetworkFileItem?>(null) }

    val watchedCount = remember(state.visibleItems, watchHistoryMap) {
        state.visibleItems.count { item ->
            if (item.isDirectory) false
            else {
                val h = watchHistoryMap[item.fullUri]
                h != null && (h.completed || h.progressFraction >= 0.90f)
            }
        }
    }

    val displayedItems = remember(state.visibleItems, watchHistoryMap, hideWatched) {
        if (!hideWatched) state.visibleItems
        else state.visibleItems.filter { item ->
            if (item.isDirectory) true
            else {
                val h = watchHistoryMap[item.fullUri]
                !(h != null && (h.completed || h.progressFraction >= 0.90f))
            }
        }
    }
    var pendingDeleteItem by remember { mutableStateOf<NetworkFileItem?>(null) }
    var showJumpOverlay by remember { mutableStateOf(false) }
    var overlayLetter by remember { mutableStateOf("") }
    var overlayHideToken by remember { mutableIntStateOf(0) }
    val focusTracker = remember {
        object {
            var focusedIndex = 0
            var lastFocusMoveMs = 0L
            var fastMoveStreak = 0
        }
    }
    val restoreFocusRequester = remember { FocusRequester() }

    // Restore scroll position & exact item focus cleanly whenever a folder finishes loading or changes
    LaunchedEffect(
        state.server?.id,
        state.currentPath,
        state.currentDirectUri,
        state.isLoading,
        state.initialScrollIndex,
        displayedItems.isNotEmpty()
    ) {
        if (state.isLoading || displayedItems.isEmpty() || showSearchBar || state.searchQuery.isNotBlank()) return@LaunchedEffect
        val target = state.initialScrollIndex.coerceIn(0, (displayedItems.size - 1).coerceAtLeast(0))
        if (state.viewMode == ViewMode.LIST) {
            listState.scrollToItem(target)
        } else {
            gridState.scrollToItem(target)
        }
        delay(50)
        runCatching { restoreFocusRequester.requestFocus() }
    }

    // Build A–Z jump map once per directory change
    val letterIndexMap = remember(displayedItems) {
        val map = LinkedHashMap<Char, Int>()
        displayedItems.forEachIndexed { idx, item ->
            val letter = item.firstLetter
            if (!map.containsKey(letter)) {
                map[letter] = idx
            }
        }
        map
    }

    // Track focused item's letter directly without recomposing the screen on every single D-pad move!
    fun onItemFocused(index: Int, item: NetworkFileItem) {
        val prevIndex = focusTracker.focusedIndex
        focusTracker.focusedIndex = index
        if (!showAlphabetOverlay || state.visibleItems.size < 16 || index == prevIndex) return
        val now = System.currentTimeMillis()
        if (now - focusTracker.lastFocusMoveMs < 420L) {
            focusTracker.fastMoveStreak++
        } else {
            focusTracker.fastMoveStreak = 1
        }
        focusTracker.lastFocusMoveMs = now
        if (focusTracker.fastMoveStreak >= 3) {
            overlayLetter = item.firstLetter.toString()
            showJumpOverlay = true
            overlayHideToken++
        }
    }

    // Auto-hide floating letter overlay smoothly once rapid scrolling stops
    LaunchedEffect(showJumpOverlay, overlayHideToken) {
        if (showJumpOverlay) {
            delay(650)
            if (System.currentTimeMillis() - focusTracker.lastFocusMoveMs >= 600L) {
                showJumpOverlay = false
                focusTracker.fastMoveStreak = 0
            }
        }
    }

    val isCurrentFolderPinned = state.currentFolderUri in favoriteUris

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        // --- Top Header: Back + Breadcrumbs + Action Pills ---
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HeaderIconPill(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = str(R.string.cd_back),
                onClick = onNavigateUp
            )

            // Breadcrumb bar
            LazyRow(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(
                    items = state.breadcrumbs,
                    key = { idx, crumb -> "${idx}_$crumb" },
                    contentType = { _, _ -> "breadcrumb" }
                ) { idx, crumb ->
                    val isLast = idx == state.breadcrumbs.lastIndex
                    Surface(
                        onClick = { onNavigateToBreadcrumb(idx) },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (isLast) AvpColors.SurfaceElevated else Color.Transparent,
                            focusedContainerColor = AvpColors.SurfaceFocused,
                            contentColor = if (isLast) AvpColors.TextPrimary else AvpColors.TextSecondary,
                            focusedContentColor = Color.White
                        ),
                        border = ClickableSurfaceDefaults.border(
                            focusedBorder = Border(BorderStroke(1.5.dp, AvpColors.Primary))
                        )
                    ) {
                        Text(
                            text = crumb,
                            style = if (isLast) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    if (!isLast) {
                        Text(
                            text = "›",
                            color = AvpColors.TextMuted,
                            fontSize = 16.sp,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                    }
                }
            }

            if (state.isRefreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = AvpColors.Primary
                )
            }

            if (watchedCount > 0 || hideWatched) {
                HeaderTextPill(
                    icon = Icons.Rounded.CheckCircle,
                    label = if (hideWatched) str(R.string.watched_hidden) else str(R.string.hide_watched_count, watchedCount),
                    tint = if (hideWatched) AvpColors.Secondary else AvpColors.TextSecondary,
                    onClick = { hideWatched = !hideWatched }
                )
            }

            HeaderTextPill(
                icon = if (isCurrentFolderPinned) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                label = if (isCurrentFolderPinned) str(R.string.pinned) else str(R.string.action_pin),
                tint = if (isCurrentFolderPinned) AvpColors.FavoriteGold else AvpColors.TextPrimary,
                onClick = onTogglePinCurrentFolder
            )

            HeaderTextPill(
                icon = Icons.AutoMirrored.Rounded.Sort,
                label = state.sortOrder.shortLabel,
                onClick = onCycleSortOrder
            )

            HeaderIconPill(
                icon = if (state.viewMode == ViewMode.LIST) Icons.Rounded.GridView else Icons.AutoMirrored.Rounded.ViewList,
                contentDescription = str(R.string.cd_toggle_view),
                onClick = onToggleViewMode
            )

            HeaderIconPill(
                icon = Icons.Rounded.Search,
                contentDescription = str(R.string.cd_filter),
                tint = if (showSearchBar || state.searchQuery.isNotEmpty()) AvpColors.Primary else AvpColors.TextPrimary,
                onClick = {
                    showSearchBar = !showSearchBar
                    if (!showSearchBar && state.searchQuery.isNotEmpty()) {
                        onSearchQueryChange("")
                    }
                }
            )

            HeaderIconPill(
                icon = Icons.Rounded.Refresh,
                contentDescription = str(R.string.cd_refresh),
                onClick = onRefresh
            )
        }

        // Optional Filter Input Bar
        AnimatedVisibility(visible = showSearchBar) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text(str(R.string.filter_files_placeholder), color = AvpColors.TextMuted) },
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

        // Subtle stats line
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val folderCount = remember(state.visibleItems) { state.visibleItems.count { it.isDirectory } }
            val videoCount = state.visibleItems.size - folderCount
            Text(
                text = buildString {
                    if (folderCount > 0) append(str(R.string.folders_count, folderCount))
                    if (folderCount > 0 && videoCount > 0) append("  •  ")
                    if (videoCount > 0) append(str(R.string.videos_count, videoCount))
                    if (folderCount == 0 && videoCount == 0 && !state.isLoading) append(str(R.string.empty_folder))
                },
                style = MaterialTheme.typography.bodyMedium,
                color = AvpColors.TextSecondary
            )
            Text(
                text = str(R.string.browser_hint),
                style = MaterialTheme.typography.labelMedium,
                color = AvpColors.TextMuted
            )
        }

        // --- Main Content Area + Right A-Z Quick Jump Rail ---
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.isLoading -> {
                    ShimmerLoadingList()
                }

                state.errorMessage != null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = str(R.string.could_not_load_folder),
                                style = MaterialTheme.typography.titleLarge,
                                color = AvpColors.Danger
                            )
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = AvpColors.TextSecondary
                            )
                            HeaderTextPill(
                                icon = Icons.Rounded.Refresh,
                                label = str(R.string.action_retry),
                                onClick = onRefresh
                            )
                        }
                    }
                }

                displayedItems.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = when {
                                state.searchQuery.isNotBlank() -> str(R.string.no_files_match, state.searchQuery)
                                hideWatched && state.visibleItems.isNotEmpty() -> str(R.string.all_watched)
                                else -> str(R.string.no_supported_here)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = AvpColors.TextSecondary
                        )
                    }
                }

                else -> {
                    Row(modifier = Modifier.fillMaxSize()) {
                        // Main File List or Grid
                        val restoreIdx = state.initialScrollIndex.coerceIn(0, (displayedItems.size - 1).coerceAtLeast(0))
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            if (state.viewMode == ViewMode.LIST) {
                                LazyColumn(
                                    state = listState,
                                    contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp, end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    itemsIndexed(
                                        items = displayedItems,
                                        key = { _, item -> item.id },
                                        contentType = { _, item -> if (item.isDirectory) "folder" else "video" }
                                    ) { index, item ->
                                        FileListRow(
                                            item = item,
                                            isFavorite = item.fullUri in favoriteUris,
                                            history = watchHistoryMap[item.fullUri],
                                            modifier = if (index == restoreIdx) Modifier.focusRequester(restoreFocusRequester) else Modifier,
                                            onFocused = { onItemFocused(index, item) },
                                            onClick = {
                                                if (item.isDirectory) {
                                                    onOpenDirectory(item, index)
                                                } else {
                                                    onPlayVideo(item, false)
                                                }
                                            },
                                            onLongClick = { contextItem = item }
                                        )
                                    }
                                }
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(minSize = 185.dp),
                                    state = gridState,
                                    contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp, end = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    gridItemsIndexed(
                                        items = displayedItems,
                                        key = { _, item -> item.id },
                                        contentType = { _, item -> if (item.isDirectory) "folder_grid" else "video_grid" }
                                    ) { index, item ->
                                        FileGridCard(
                                            item = item,
                                            isFavorite = item.fullUri in favoriteUris,
                                            history = watchHistoryMap[item.fullUri],
                                            modifier = if (index == restoreIdx) Modifier.focusRequester(restoreFocusRequester) else Modifier,
                                            onFocused = { onItemFocused(index, item) },
                                            onClick = {
                                                if (item.isDirectory) {
                                                    onOpenDirectory(item, index)
                                                } else {
                                                    onPlayVideo(item, false)
                                                }
                                            },
                                            onLongClick = { contextItem = item }
                                        )
                                    }
                                }
                            }
                        }

                        // A–Z Quick Jump Rail (shown when folder has 10+ items)
                        if (displayedItems.size >= 10 && letterIndexMap.size >= 3) {
                            AlphabetJumpRail(
                                letterIndexMap = letterIndexMap,
                                onJumpToLetter = { letter, targetIdx ->
                                    overlayLetter = letter.toString()
                                    focusTracker.lastFocusMoveMs = System.currentTimeMillis()
                                    showJumpOverlay = true
                                    overlayHideToken++
                                    scope.launch {
                                        if (state.viewMode == ViewMode.LIST) {
                                            listState.scrollToItem(targetIdx)
                                        } else {
                                            gridState.scrollToItem(targetIdx)
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // Floating translucent letter overlay for ultra-fast visual feedback
            androidx.compose.animation.AnimatedVisibility(
                visible = showJumpOverlay && overlayLetter.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(AvpColors.SurfaceElevated.copy(alpha = 0.92f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = overlayLetter,
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold,
                        color = AvpColors.Primary
                    )
                }
            }
        }
    }

    // Long-press context action dialog
    contextItem?.let { item ->
        val isFav = item.fullUri in favoriteUris
        val history = watchHistoryMap[item.fullUri]
        val isWatched = history != null && (history.completed || history.progressFraction >= 0.90f)

        ItemContextDialog(
            item = item,
            isFavorite = isFav,
            isWatched = isWatched,
            onDismiss = { contextItem = null },
            onToggleFavorite = {
                onToggleFavoriteItem(item)
                contextItem = null
            },
            onPlayFromBeginning = {
                onPlayVideo(item, true)
                contextItem = null
            },
            onToggleWatched = {
                onMarkWatched(item, !isWatched)
                contextItem = null
            },
            onRequestDelete = {
                contextItem = null
                pendingDeleteItem = item
            }
        )
    }

    // Delete confirmation dialog
    pendingDeleteItem?.let { item ->
        DeleteConfirmationDialog(
            item = item,
            onDismiss = { pendingDeleteItem = null },
            onConfirmDelete = {
                pendingDeleteItem = null
                onDeleteItem(item)
            }
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FileListRow(
    item: NetworkFileItem,
    isFavorite: Boolean,
    history: WatchHistoryEntity?,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.014f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AvpColors.Surface.copy(alpha = 0.88f),
            focusedContainerColor = AvpColors.SurfaceFocused,
            contentColor = AvpColors.TextPrimary,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, AvpColors.PrimaryGlow))
        ),
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { if (it.isFocused) onFocused() }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (item.isDirectory) AvpColors.Primary.copy(alpha = 0.16f)
                            else AvpColors.Secondary.copy(alpha = 0.14f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (item.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = if (item.isDirectory) AvpColors.Primary else AvpColors.Secondary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val isWatched = history != null && (history.completed || history.progressFraction >= 0.90f)
                    if (history != null && !isWatched && history.positionMs > 5_000L && history.durationMs > 0L) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = str(R.string.resume_at, FileFormatUtils.formatDuration(history.positionMs), FileFormatUtils.formatDuration(history.durationMs)),
                            style = MaterialTheme.typography.labelMedium,
                            color = AvpColors.Secondary
                        )
                    }
                }

                // Subtle quality/format pills parsed from filename (purely visual)
                if (item.qualityBadges.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(end = 10.dp)
                    ) {
                        item.qualityBadges.forEach { badge ->
                            val isHighlight = badge == "4K" || badge == "HDR"
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(
                                        if (isHighlight) AvpColors.Primary.copy(alpha = 0.22f)
                                        else AvpColors.Background.copy(alpha = 0.55f)
                                    )
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = badge,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isHighlight) AvpColors.PrimaryGlow else AvpColors.TextSecondary
                                )
                            }
                        }
                    }
                }

                if (isFavorite) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = str(R.string.cd_favorite),
                        tint = AvpColors.FavoriteGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                }

                if (history != null && (history.completed || history.progressFraction >= 0.90f)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x2E22C55E))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = str(R.string.watched),
                            tint = Color(0xFF4ADE80),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = str(R.string.watched),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF4ADE80)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                }

                if (item.formattedSize.isNotEmpty()) {
                    Text(
                        text = item.formattedSize,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AvpColors.TextSecondary
                    )
                    Spacer(Modifier.width(12.dp))
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(AvpColors.Background.copy(alpha = 0.65f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = item.extensionLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = AvpColors.TextSecondary
                    )
                }
            }

            val isRowWatched = history != null && (history.completed || history.progressFraction >= 0.90f)
            if (history != null && !isRowWatched && history.progressFraction > 0.01f) {
                LinearProgressIndicator(
                    progress = { history.progressFraction },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = AvpColors.Primary,
                    trackColor = AvpColors.Divider
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FileGridCard(
    item: NetworkFileItem,
    isFavorite: Boolean,
    history: WatchHistoryEntity?,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AvpColors.Surface.copy(alpha = 0.88f),
            focusedContainerColor = AvpColors.SurfaceFocused,
            contentColor = AvpColors.TextPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, AvpColors.PrimaryGlow))
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(132.dp)
            .onFocusChanged { if (it.isFocused) onFocused() }
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (item.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = if (item.isDirectory) AvpColors.Primary else AvpColors.Secondary,
                    modifier = Modifier.size(30.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    item.qualityBadges.firstOrNull()?.let { badge ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(AvpColors.Primary.copy(alpha = 0.2f))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(badge, style = MaterialTheme.typography.labelMedium, color = AvpColors.PrimaryGlow)
                        }
                    }
                    if (isFavorite) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = AvpColors.FavoriteGold,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (history != null && (history.completed || history.progressFraction >= 0.90f)) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = AvpColors.Secondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Column {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.formattedSize.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.formattedSize,
                        style = MaterialTheme.typography.labelMedium,
                        color = AvpColors.TextSecondary
                    )
                }
                val isRowWatched = history != null && (history.completed || history.progressFraction >= 0.90f)
            if (history != null && !isRowWatched && history.progressFraction > 0.01f) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { history.progressFraction },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                        color = AvpColors.Primary,
                        trackColor = AvpColors.Divider
                    )
                }
            }
        }
    }
}

@Composable
private fun ShimmerLoadingList() {
    val infiniteTransition = rememberInfiniteTransition(label = "shimmer")
    val alphaState = infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmerAlpha"
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 4.dp, end = 12.dp)
            .graphicsLayer { alpha = alphaState.value }
    ) {
        repeat(8) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AvpColors.Surface)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AvpColors.SurfaceElevated)
                )
                Spacer(Modifier.width(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (it % 2 == 0) 0.55f else 0.42f)
                        .height(16.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(AvpColors.SurfaceElevated)
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AlphabetJumpRail(
    letterIndexMap: Map<Char, Int>,
    onJumpToLetter: (Char, Int) -> Unit
) {
    val activeLetters = remember(letterIndexMap) {
        ALPHABET.filter { letterIndexMap.containsKey(it) }
    }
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
                onClick = { onJumpToLetter(letter, targetIdx) },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = Color.Transparent,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = AvpColors.TextSecondary,
                    focusedContentColor = Color.White
                ),
                modifier = Modifier
                    .size(26.dp)
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            onJumpToLetter(letter, targetIdx)
                        }
                    }
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = letter.toString(),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HeaderIconPill(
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
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(imageVector = icon, contentDescription = contentDescription, modifier = Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HeaderTextPill(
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
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text = label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ItemContextDialog(
    item: NetworkFileItem,
    isFavorite: Boolean,
    isWatched: Boolean,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayFromBeginning: () -> Unit,
    onToggleWatched: () -> Unit,
    onRequestDelete: () -> Unit
) {
    // Guard against the trailing ACTION_UP from the user's long-press OK key
    // accidentally triggering the first menu item the moment the dialog opens!
    var hasSeenFreshKeyDown by remember { mutableStateOf(false) }
    val firstItemFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { firstItemFocus.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(420.dp)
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
                                if (native.repeatCount == 0) {
                                    hasSeenFreshKeyDown = true
                                } else if (!hasSeenFreshKeyDown) {
                                    // Swallow key-repeat events still coming from the long-press
                                    return@onPreviewKeyEvent true
                                }
                            }
                            android.view.KeyEvent.ACTION_UP -> {
                                if (!hasSeenFreshKeyDown) {
                                    // Swallow the trailing release of the long-press!
                                    return@onPreviewKeyEvent true
                                }
                            }
                        }
                    }
                    false
                }
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.titleLarge,
                color = AvpColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))

            DialogActionRow(
                icon = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                label = if (isFavorite) str(R.string.remove_from_favorites) else str(R.string.pin_to_favorites),
                modifier = Modifier.focusRequester(firstItemFocus),
                onClick = onToggleFavorite
            )

            if (!item.isDirectory) {
                DialogActionRow(
                    icon = Icons.Rounded.PlayArrow,
                    label = str(R.string.play_from_beginning),
                    onClick = onPlayFromBeginning
                )
                DialogActionRow(
                    icon = Icons.Rounded.CheckCircle,
                    label = if (isWatched) str(R.string.mark_unwatched) else str(R.string.mark_watched),
                    onClick = onToggleWatched
                )
            }

            DialogActionRow(
                icon = Icons.Rounded.DeleteForever,
                label = if (item.isDirectory) str(R.string.delete_folder) else str(R.string.delete_file),
                danger = true,
                onClick = onRequestDelete
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DeleteConfirmationDialog(
    item: NetworkFileItem,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { cancelFocus.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteForever,
                    contentDescription = null,
                    tint = AvpColors.Danger,
                    modifier = Modifier.size(28.dp)
                )
                Text(
                    text = if (item.isDirectory) str(R.string.delete_folder_q) else str(R.string.delete_file_q),
                    style = MaterialTheme.typography.headlineMedium,
                    color = AvpColors.TextPrimary
                )
            }

            Text(
                text = if (item.isDirectory) {
                    str(R.string.delete_folder_confirm, item.name)
                } else {
                    str(R.string.delete_item_confirm, item.name)
                },
                style = MaterialTheme.typography.bodyLarge,
                color = AvpColors.TextSecondary
            )

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    onClick = onDismiss,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.Surface,
                        focusedContainerColor = AvpColors.Primary,
                        contentColor = AvpColors.TextPrimary,
                        focusedContentColor = Color.White
                    ),
                    modifier = Modifier.weight(1f).focusRequester(cancelFocus)
                ) {
                    Box(modifier = Modifier.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                        Text(str(R.string.action_cancel), style = MaterialTheme.typography.titleMedium)
                    }
                }

                Surface(
                    onClick = onConfirmDelete,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.Danger.copy(alpha = 0.22f),
                        focusedContainerColor = AvpColors.Danger,
                        contentColor = AvpColors.Danger,
                        focusedContentColor = Color.White
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(modifier = Modifier.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                        Text(str(R.string.yes_delete), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DialogActionRow(
    icon: ImageVector,
    label: String,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (danger) AvpColors.Danger.copy(alpha = 0.14f) else AvpColors.Surface,
            focusedContainerColor = if (danger) AvpColors.Danger else AvpColors.Primary,
            contentColor = if (danger) AvpColors.Danger else AvpColors.TextPrimary,
            focusedContentColor = Color.White
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(text = label, style = MaterialTheme.typography.titleMedium)
        }
    }
}
