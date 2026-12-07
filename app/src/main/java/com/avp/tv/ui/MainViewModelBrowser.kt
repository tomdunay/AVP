package com.avp.tv.ui

import androidx.lifecycle.viewModelScope
import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.data.db.ServerEntity
import com.avp.tv.data.model.DiscoveredDevice
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.model.SortOrder
import com.avp.tv.data.model.ViewMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Network browsing: LAN discovery, opening servers/favorites, directory navigation, sorting/search, favorites and saved servers.
// Split out of MainViewModel.kt; these are extensions so call sites are unchanged.

fun MainViewModel.startLanDiscovery() {
    lanDiscovery.startDiscovery()
}

fun MainViewModel.stopLanDiscovery() {
    lanDiscovery.stopDiscovery()
}

fun MainViewModel.rememberScrollIndex(index: Int) {
    val st = _browserState.value
    val srv = st.server ?: return
    scrollMemory[networkRepo.cacheKey(srv, st.currentPath, st.currentDirectUri)] = index
}

fun MainViewModel.openDiscoveredDevice(device: DiscoveredDevice) {
    val transientServer = NetworkServer(
        id = 0L,
        name = device.name,
        protocol = device.protocol,
        host = device.host,
        port = device.port
    )
    openServer(transientServer, initialPath = "", initialDirectUri = device.uri)
}

fun MainViewModel.openServer(server: NetworkServer, initialPath: String = "", initialDirectUri: String? = null) {
    val currentSettings = settings.value
    val cleanPath = initialPath.trim('/')
    val rootStack = mutableListOf(
        BrowserStackEntry(
            label = server.name,
            path = "",
            directUri = if (cleanPath.isBlank()) initialDirectUri else null
        )
    )
    if (cleanPath.isNotBlank()) {
        val parts = cleanPath.split('/').filter { it.isNotBlank() }
        parts.forEachIndexed { idx, part ->
            val subPath = parts.take(idx + 1).joinToString("/")
            rootStack.add(
                BrowserStackEntry(
                    label = part,
                    path = subPath,
                    directUri = if (idx == parts.lastIndex) initialDirectUri else null
                )
            )
        }
    }
    _browserState.update {
        it.copy(
            server = server,
            currentPath = cleanPath,
            currentDirectUri = initialDirectUri,
            navStack = rootStack,
            searchQuery = "",
            sortOrder = currentSettings.defaultSortOrder,
            viewMode = currentSettings.defaultViewMode,
            errorMessage = null
        )
    }
    loadCurrentDirectory(forceRefresh = false)
}

fun MainViewModel.openFavorite(favorite: FavoriteEntity) {
    viewModelScope.launch {
        // Handle pinned IPTV country favorites
        if (favorite.protocol == "IPTV_COUNTRY" || favorite.fullUri.startsWith("iptv-country://")) {
            val country = favorite.path.ifBlank { favorite.fullUri.removePrefix("iptv-country://") }
            _browserState.update { it.copy(server = null, currentPath = "", rawItems = emptyList(), visibleItems = emptyList()) }
            _selectedSection.value = NavSection.IPTV
            if (_iptvState.value.countries.isEmpty()) {
                loadIptv(forceRefresh = false)
            }
            selectIptvCountry(country)
            return@launch
        }
        if (!favorite.isDirectory) {
            val item = NetworkFileItem(
                id = favorite.fullUri,
                name = favorite.alias,
                path = favorite.path,
                fullUri = favorite.fullUri,
                isDirectory = false,
                isVideo = true,
                protocol = NetworkProtocol.fromName(favorite.protocol),
                serverId = favorite.serverId
            )
            playDirectItem(item)
            return@launch
        }
        val server = if (favorite.serverId > 0L) {
            db.serverDao().getById(favorite.serverId)?.toModel()
        } else null

        if (server != null) {
            openServer(server, favorite.path, initialDirectUri = favorite.fullUri)
        } else {
            val fallbackServer = NetworkServer(
                id = 0L,
                name = favorite.alias,
                protocol = NetworkProtocol.fromName(favorite.protocol),
                host = android.net.Uri.parse(favorite.fullUri).host ?: favorite.alias
            )
            openServer(fallbackServer, "", initialDirectUri = favorite.fullUri)
        }
    }
}

fun MainViewModel.openDirectory(item: NetworkFileItem, currentFocusedIndex: Int) {
    rememberScrollIndex(currentFocusedIndex)
    val newEntry = BrowserStackEntry(
        label = item.name,
        path = item.path.trim('/'),
        directUri = item.fullUri
    )
    _browserState.update {
        it.copy(
            currentPath = newEntry.path,
            currentDirectUri = newEntry.directUri,
            navStack = it.navStack + newEntry,
            searchQuery = "",
            errorMessage = null
        )
    }
    loadCurrentDirectory(forceRefresh = false)
}

fun MainViewModel.navigateUp(): Boolean {
    val state = _browserState.value
    if (state.server == null) return false
    if (state.navStack.size <= 1) {
        _browserState.update {
            it.copy(
                server = null,
                currentPath = "",
                currentDirectUri = null,
                navStack = emptyList(),
                rawItems = emptyList(),
                visibleItems = emptyList(),
                errorMessage = null
            )
        }
        return true
    }
    val popped = state.navStack.dropLast(1)
    val top = popped.last()
    _browserState.update {
        it.copy(
            currentPath = top.path,
            currentDirectUri = top.directUri,
            navStack = popped,
            searchQuery = "",
            errorMessage = null
        )
    }
    loadCurrentDirectory(forceRefresh = false)
    return true
}

fun MainViewModel.navigateToBreadcrumb(index: Int) {
    val state = _browserState.value
    if (state.server == null || index < 0 || index >= state.navStack.size) return
    if (index == state.navStack.lastIndex) return
    val trimmed = state.navStack.take(index + 1)
    val top = trimmed.last()
    _browserState.update {
        it.copy(
            currentPath = top.path,
            currentDirectUri = top.directUri,
            navStack = trimmed,
            searchQuery = "",
            errorMessage = null
        )
    }
    loadCurrentDirectory(forceRefresh = false)
}

fun MainViewModel.refreshCurrentDirectory() {
    loadCurrentDirectory(forceRefresh = true)
}

internal fun MainViewModel.loadCurrentDirectory(forceRefresh: Boolean) {
    val state = _browserState.value
    val server = state.server ?: return
    val path = state.currentPath
    val directUri = state.currentDirectUri
    val showHidden = settings.value.showHiddenFiles
    val savedIndex = scrollMemory[networkRepo.cacheKey(server, path, directUri)] ?: 0

    loadJob?.cancel()
    loadJob = viewModelScope.launch {
        val cachedEntry = networkRepo.getCachedEntry(server, path, directUri)
        val cacheAgeMs = cachedEntry?.let { System.currentTimeMillis() - it.timestampMs } ?: Long.MAX_VALUE
        val isFreshCache = cachedEntry != null && cachedEntry.items.isNotEmpty() && cacheAgeMs < 5 * 60_000L

        // Instant <5ms load for any recently visited folder — ZERO redundant network/MediaBrowser call!
        if (isFreshCache && !forceRefresh) {
            val sorted = withContext(Dispatchers.Default) {
                networkRepo.sortAndFilter(cachedEntry!!.items, _browserState.value.sortOrder, showHidden, _browserState.value.searchQuery)
            }
            _browserState.update {
                it.copy(
                    rawItems = cachedEntry!!.items,
                    visibleItems = sorted,
                    isLoading = false,
                    isRefreshing = false,
                    errorMessage = null,
                    initialScrollIndex = savedIndex
                )
            }
            return@launch
        }

        _browserState.update {
            it.copy(
                isLoading = cachedEntry == null || cachedEntry.items.isEmpty(),
                isRefreshing = cachedEntry != null && cachedEntry.items.isNotEmpty(),
                errorMessage = null,
                initialScrollIndex = savedIndex
            )
        }

        val result = networkRepo.listDirectory(server, path, directUri = directUri, forceRefresh = true)
        result.onSuccess { items ->
            val sorted = withContext(Dispatchers.Default) {
                networkRepo.sortAndFilter(items, _browserState.value.sortOrder, settings.value.showHiddenFiles, _browserState.value.searchQuery)
            }
            _browserState.update { cur ->
                if (cur.server?.id == server.id && cur.currentPath == path && cur.currentDirectUri == directUri) {
                    cur.copy(
                        rawItems = items,
                        visibleItems = sorted,
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = null,
                        initialScrollIndex = savedIndex
                    )
                } else cur
            }
        }.onFailure { err ->
            _browserState.update { cur ->
                if (cur.server?.id == server.id && cur.currentPath == path && cur.currentDirectUri == directUri) {
                    cur.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = err.message ?: "Unable to open network location"
                    )
                } else cur
            }
        }
    }
}

fun MainViewModel.cycleSortOrder() {
    val nextIdx = (_browserState.value.sortOrder.ordinal + 1) % SortOrder.entries.size
    val next = SortOrder.entries[nextIdx]
    viewModelScope.launch {
        val sorted = withContext(Dispatchers.Default) {
            networkRepo.sortAndFilter(
                _browserState.value.rawItems,
                next,
                settings.value.showHiddenFiles,
                _browserState.value.searchQuery
            )
        }
        _browserState.update { it.copy(sortOrder = next, visibleItems = sorted) }
    }
}

fun MainViewModel.toggleViewMode() {
    val next = if (_browserState.value.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
    _browserState.update { it.copy(viewMode = next) }
}

fun MainViewModel.updateSearchQuery(query: String) {
    viewModelScope.launch {
        val sorted = withContext(Dispatchers.Default) {
            networkRepo.sortAndFilter(
                _browserState.value.rawItems,
                _browserState.value.sortOrder,
                settings.value.showHiddenFiles,
                query
            )
        }
        _browserState.update { it.copy(searchQuery = query, visibleItems = sorted) }
    }
}

// --- Favorites ---

fun MainViewModel.toggleFavoriteItem(item: NetworkFileItem) {
    viewModelScope.launch {
        val existing = db.favoriteDao().getByUri(item.fullUri)
        if (existing != null) {
            db.favoriteDao().deleteById(existing.id)
            showToast("Removed '${existing.alias}' from Favorites")
        } else {
            db.favoriteDao().insert(
                FavoriteEntity(
                    alias = item.name,
                    serverId = item.serverId,
                    path = item.path,
                    fullUri = item.fullUri,
                    protocol = item.protocol.name,
                    isDirectory = item.isDirectory
                )
            )
            showToast("Pinned '${item.name}' to Favorites")
        }
    }
}

fun MainViewModel.togglePinCurrentFolder() {
    val state = _browserState.value
    val server = state.server ?: return
    val uri = state.currentFolderUri
    val defaultAlias = state.breadcrumbs.lastOrNull() ?: server.name
    viewModelScope.launch {
        val existing = db.favoriteDao().getByUri(uri)
        if (existing != null) {
            db.favoriteDao().deleteById(existing.id)
            showToast("Removed '${existing.alias}' from Favorites")
        } else {
            db.favoriteDao().insert(
                FavoriteEntity(
                    alias = defaultAlias,
                    serverId = server.id,
                    path = state.currentPath,
                    fullUri = uri,
                    protocol = server.protocol.name,
                    isDirectory = true
                )
            )
            showToast("Pinned '$defaultAlias' to Favorites")
        }
    }
}

fun MainViewModel.renameFavorite(favorite: FavoriteEntity, newAlias: String) {
    val trimmed = newAlias.trim()
    if (trimmed.isEmpty()) return
    viewModelScope.launch {
        db.favoriteDao().update(favorite.copy(alias = trimmed))
        showToast("Renamed favorite to '$trimmed'")
    }
}

fun MainViewModel.removeFavorite(id: Long) {
    viewModelScope.launch {
        db.favoriteDao().deleteById(id)
        showToast("Removed from Favorites")
    }
}

// --- Servers ---

fun MainViewModel.saveServer(server: NetworkServer, onSaved: (Long) -> Unit = {}) {
    viewModelScope.launch {
        val id = db.serverDao().upsert(ServerEntity.fromModel(server))
        showToast("Saved '${server.name}'")
        onSaved(id)
    }
}

fun MainViewModel.deleteServer(serverId: Long) {
    viewModelScope.launch {
        db.serverDao().deleteById(serverId)
        showToast("Server deleted")
    }
}

suspend fun MainViewModel.testServerConnection(server: NetworkServer): Result<String> =
    networkRepo.testConnection(server)
