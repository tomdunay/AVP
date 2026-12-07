package com.avp.tv.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.ViewMode
import com.avp.tv.ui.BrowserUiState
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    BackHandler { onNavigateUp() }

    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    var showSearchBar by remember { mutableStateOf(false) }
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
    var focusedIndex by remember { mutableIntStateOf(0) }
    var showJumpOverlay by remember { mutableStateOf(false) }
    var overlayLetter by remember { mutableStateOf("") }
    var lastFocusMoveMs by remember { mutableLongStateOf(0L) }
    var fastMoveStreak by remember { mutableIntStateOf(0) }
    val restoreFocusRequester = remember { FocusRequester() }

    // Restore scroll position & exact item focus cleanly when switching/returning to folders
    LaunchedEffect(state.server?.id, state.currentPath, state.initialScrollIndex, state.visibleItems.isNotEmpty()) {
        if (state.visibleItems.isEmpty()) return@LaunchedEffect
        val target = state.initialScrollIndex.coerceIn(0, (state.visibleItems.size - 1).coerceAtLeast(0))
        if (state.viewMode == ViewMode.LIST) {
            listState.scrollToItem(target)
        } else {
            gridState.scrollToItem(target)
        }
        delay(40)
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

    // Track focused item's letter directly so overlay works all the way from # / A to Z!
    fun onItemFocused(index: Int, item: NetworkFileItem) {
        val prevIndex = focusedIndex
        focusedIndex = index
        if (!showAlphabetOverlay || state.visibleItems.size < 16 || index == prevIndex) return
        val now = System.currentTimeMillis()
        if (now - lastFocusMoveMs < 420L) {
            fastMoveStreak++
        } else {
            fastMoveStreak = 1
        }
        lastFocusMoveMs = now
        if (fastMoveStreak >= 3) {
            overlayLetter = item.firstLetter.toString()
            showJumpOverlay = true
        }
    }

    // Auto-hide floating letter overlay smoothly once rapid scrolling stops
    LaunchedEffect(showJumpOverlay, lastFocusMoveMs) {
        if (showJumpOverlay) {
            delay(650)
            if (System.currentTimeMillis() - lastFocusMoveMs >= 600L) {
                showJumpOverlay = false
                fastMoveStreak = 0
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
                contentDescription = "Back",
                onClick = onNavigateUp
            )

            // Breadcrumb bar
            LazyRow(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(state.breadcrumbs) { idx, crumb ->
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
                    label = if (hideWatched) "Watched Hidden" else "Hide Watched ($watchedCount)",
                    tint = if (hideWatched) AvpColors.Secondary else AvpColors.TextSecondary,
                    onClick = { hideWatched = !hideWatched }
                )
            }

            HeaderTextPill(
                icon = if (isCurrentFolderPinned) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                label = if (isCurrentFolderPinned) "Pinned" else "Pin",
                tint = if (isCurrentFolderPinned) AvpColors.FavoriteGold else AvpColors.TextPrimary,
                onClick = onTogglePinCurrentFolder
            )

            HeaderTextPill(
                icon = Icons.AutoMirrored.Rounded.Sort,
                label = state.sortOrder.label.substringBefore(" "),
                onClick = onCycleSortOrder
            )

            HeaderIconPill(
                icon = if (state.viewMode == ViewMode.LIST) Icons.Rounded.GridView else Icons.AutoMirrored.Rounded.ViewList,
                contentDescription = "Toggle View",
                onClick = onToggleViewMode
            )

            HeaderIconPill(
                icon = Icons.Rounded.Search,
                contentDescription = "Filter",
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
                contentDescription = "Refresh",
                onClick = onRefresh
            )
        }

        // Optional Filter Input Bar
        AnimatedVisibility(visible = showSearchBar) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Filter files in this folder...", color = AvpColors.TextMuted) },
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
                    if (folderCount > 0) append("$folderCount folder${if (folderCount == 1) "" else "s"}")
                    if (folderCount > 0 && videoCount > 0) append("  •  ")
                    if (videoCount > 0) append("$videoCount video${if (videoCount == 1) "" else "s"}")
                    if (folderCount == 0 && videoCount == 0 && !state.isLoading) append("Empty folder")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = AvpColors.TextSecondary
            )
            Text(
                text = "Hold OK for options  •  Right edge for A–Z jump",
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
                                text = "Could not load folder",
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
                                label = "Retry",
                                onClick = onRefresh
                            )
                        }
                    }
                }

                state.visibleItems.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (state.searchQuery.isNotBlank()) {
                                "No files match \"${state.searchQuery}\""
                            } else {
                                "No folders or supported videos here"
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
                                    lastFocusMoveMs = System.currentTimeMillis()
                                    showJumpOverlay = true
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
        val isWatched = history?.completed == true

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
