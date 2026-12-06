package com.avp.tv.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.avp.tv.AvpApplication
import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.data.db.ServerEntity
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.data.iptv.IptvCountryGroup
import com.avp.tv.data.model.ColorPreset
import com.avp.tv.data.model.DeinterlaceMode
import com.avp.tv.data.model.DiscoveredDevice
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.HwDecodingMode
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.model.ResumeMode
import com.avp.tv.data.model.SharpeningLevel
import com.avp.tv.data.model.SortOrder
import com.avp.tv.data.model.ViewMode
import com.avp.tv.data.prefs.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class NavSection(val label: String) {
    FAVORITES("Favorites"),
    NETWORK("Network"),
    RECENT("Continue"),
    IPTV("IPTV"),
    SETTINGS("Settings")
}

data class IptvUiState(
    val countries: List<IptvCountryGroup> = emptyList(),
    val selectedCountry: String? = null,
    val isLoading: Boolean = false,
    val isBackgroundUpdating: Boolean = false,
    val lastUpdatedMs: Long = 0L,
    val errorMessage: String? = null,
    val searchQuery: String = "",
    val savedChannelIndexByCountry: Map<String, Int> = emptyMap(),
    val savedCountryGridIndex: Int = 0
) {
    val totalChannels: Int
        get() = countries.sumOf { it.channels.size }

    val activeCountryGroup: IptvCountryGroup?
        get() = selectedCountry?.let { name -> countries.firstOrNull { it.country == name } }

    val activeSavedChannelIndex: Int
        get() = selectedCountry?.let { savedChannelIndexByCountry[it] } ?: 0
}

data class BrowserStackEntry(
    val label: String,
    val path: String,
    val directUri: String? = null
)

data class BrowserUiState(
    val server: NetworkServer? = null,
    val currentPath: String = "",
    val currentDirectUri: String? = null,
    val navStack: List<BrowserStackEntry> = emptyList(),
    val rawItems: List<NetworkFileItem> = emptyList(),
    val visibleItems: List<NetworkFileItem> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val sortOrder: SortOrder = SortOrder.NAME_ASC,
    val viewMode: ViewMode = ViewMode.LIST,
    val searchQuery: String = "",
    val initialScrollIndex: Int = 0
) {
    val breadcrumbs: List<String>
        get() {
            if (navStack.isNotEmpty()) return navStack.map { it.label }
            val srv = server ?: return emptyList()
            val list = mutableListOf(srv.name)
            if (currentPath.isNotBlank()) {
                list.addAll(currentPath.split('/').filter { it.isNotBlank() })
            }
            return list
        }

    val currentFolderUri: String
        get() = currentDirectUri?.takeIf { it.isNotBlank() }
            ?: server?.let { FileFormatUtils.buildVlcUri(it, currentPath) }
            ?: ""
}

data class PlaybackSession(
    val currentItem: NetworkFileItem,
    val playlist: List<NetworkFileItem>,
    val currentIndex: Int,
    val sidecarSubtitles: List<NetworkFileItem>,
    val startPositionMs: Long,
    val server: NetworkServer?,
    val parentPath: String
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as AvpApplication
    private val db = app.database
    private val settingsRepo = app.settingsRepository
    private val networkRepo = app.networkRepository
    private val lanDiscovery = app.lanDiscoveryManager
    private val iptvRepo = app.iptvRepository

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        AppSettings()
    )

    @Volatile
    private var latestSettings: AppSettings = AppSettings()

    val servers: StateFlow<List<NetworkServer>> = db.serverDao().observeAll()
        .map { list -> list.map { it.toModel() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favorites: StateFlow<List<FavoriteEntity>> = db.favoriteDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val watchHistory: StateFlow<List<WatchHistoryEntity>> = db.watchHistoryDao().observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val watchHistoryMap: StateFlow<Map<String, WatchHistoryEntity>> = watchHistory
        .map { list -> list.associateBy { it.uri } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val favoriteUris: StateFlow<Set<String>> = favorites
        .map { list -> list.map { it.fullUri }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val discoveredDevices: StateFlow<List<DiscoveredDevice>> = lanDiscovery.devices
    val isScanningLan: StateFlow<Boolean> = lanDiscovery.isScanning

    private val _selectedSection = MutableStateFlow(NavSection.NETWORK)
    val selectedSection: StateFlow<NavSection> = _selectedSection.asStateFlow()

    private val _browserState = MutableStateFlow(BrowserUiState())
    val browserState: StateFlow<BrowserUiState> = _browserState.asStateFlow()

    private val _iptvState = MutableStateFlow(IptvUiState())
    val iptvState: StateFlow<IptvUiState> = _iptvState.asStateFlow()

    private val _playbackSession = MutableStateFlow<PlaybackSession?>(null)
    val playbackSession: StateFlow<PlaybackSession?> = _playbackSession.asStateFlow()

    private val _settingsLoaded = MutableStateFlow(false)
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded.asStateFlow()

    private val _isAppUnlocked = MutableStateFlow(false)
    val isAppUnlocked: StateFlow<Boolean> = _isAppUnlocked.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val scrollMemory = HashMap<String, Int>()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            settingsRepo.settingsFlow.collect { s ->
                latestSettings = s
                if (!_settingsLoaded.value) {
                    _settingsLoaded.value = true
                    if (!s.passwordProtectEnabled || s.appPassword.isBlank()) {
                        _isAppUnlocked.value = true
                    }
                }
                _browserState.update { state ->
                    val resortNeeded = state.rawItems.isNotEmpty()
                    val sorted = if (resortNeeded) {
                        networkRepo.sortAndFilter(state.rawItems, state.sortOrder, s.showHiddenFiles, state.searchQuery)
                    } else {
                        state.visibleItems
                    }
                    state.copy(
                        visibleItems = sorted,
                        viewMode = if (state.server == null) s.defaultViewMode else state.viewMode,
                        sortOrder = if (state.server == null) s.defaultSortOrder else state.sortOrder
                    )
                }
            }
        }
    }

    fun selectSection(section: NavSection) {
        _selectedSection.value = section
        // Close browser overlay when switching top-level rail sections
        if (_browserState.value.server != null) {
            _browserState.update { it.copy(server = null, currentPath = "", rawItems = emptyList(), visibleItems = emptyList(), errorMessage = null) }
        }
        if (section == NavSection.NETWORK) {
            if (discoveredDevices.value.isEmpty() && !isScanningLan.value) {
                startLanDiscovery()
            }
        } else if (isScanningLan.value) {
            // Release Wi-Fi MulticastLock & stop NetBIOS/UPnP broadcasts when leaving Network tab
            stopLanDiscovery()
        }
        if (section == NavSection.IPTV) {
            if (_iptvState.value.countries.isEmpty() && !_iptvState.value.isLoading) {
                loadIptv(forceRefresh = false)
            } else if (iptvRepo.isCacheStale() && !_iptvState.value.isBackgroundUpdating) {
                // Silent background auto-update when cache is >12 hours old
                autoRefreshIptvInBackground()
            }
        }
    }

    // --- IPTV ---

    fun loadIptv(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            val hasExisting = _iptvState.value.countries.isNotEmpty()
            _iptvState.update {
                it.copy(
                    isLoading = !hasExisting,
                    isBackgroundUpdating = hasExisting,
                    errorMessage = null
                )
            }
            val result = iptvRepo.loadCountryGroups(
                customUrls = latestSettings.customIptvUrls,
                forceRefresh = forceRefresh
            )
            result.onSuccess { groups ->
                _iptvState.update {
                    it.copy(
                        countries = groups,
                        isLoading = false,
                        isBackgroundUpdating = false,
                        lastUpdatedMs = iptvRepo.lastUpdatedMs,
                        errorMessage = null
                    )
                }
                // If we loaded from disk cache and it's older than 12h, auto-refresh silently in background!
                if (!forceRefresh && iptvRepo.isCacheStale()) {
                    autoRefreshIptvInBackground()
                }
            }.onFailure { err ->
                _iptvState.update {
                    it.copy(
                        isLoading = false,
                        isBackgroundUpdating = false,
                        errorMessage = err.message ?: "Unable to load IPTV channels"
                    )
                }
            }
        }
    }

    private fun autoRefreshIptvInBackground() {
        viewModelScope.launch {
            _iptvState.update { it.copy(isBackgroundUpdating = true) }
            val result = iptvRepo.loadCountryGroups(
                customUrls = latestSettings.customIptvUrls,
                forceRefresh = true
            )
            result.onSuccess { groups ->
                _iptvState.update {
                    it.copy(
                        countries = groups,
                        isBackgroundUpdating = false,
                        lastUpdatedMs = iptvRepo.lastUpdatedMs
                    )
                }
            }.onFailure {
                _iptvState.update { it.copy(isBackgroundUpdating = false) }
            }
        }
    }

    fun selectIptvCountry(country: String?, fromGridIndex: Int? = null) {
        _iptvState.update {
            it.copy(
                selectedCountry = country,
                searchQuery = "",
                savedCountryGridIndex = fromGridIndex ?: it.savedCountryGridIndex
            )
        }
    }

    fun rememberIptvChannelIndex(country: String, index: Int) {
        _iptvState.update {
            it.copy(savedChannelIndexByCountry = it.savedChannelIndexByCountry + (country to index))
        }
    }

    fun updateIptvSearch(query: String) {
        _iptvState.update { it.copy(searchQuery = query) }
    }

    fun playIptvChannel(channel: IptvChannel, siblingChannels: List<IptvChannel>, clickedIndex: Int) {
        stopLanDiscovery()
        rememberIptvChannelIndex(channel.country, clickedIndex)
        val playlist = siblingChannels.ifEmpty { listOf(channel) }.map { ch ->
            NetworkFileItem(
                id = ch.streamUrl,
                name = ch.name,
                path = ch.country,
                fullUri = ch.streamUrl,
                isDirectory = false,
                isVideo = true,
                protocol = NetworkProtocol.HTTP,
                serverId = 0L
            )
        }
        val index = playlist.indexOfFirst { it.fullUri == channel.streamUrl }.coerceAtLeast(0)
        _playbackSession.value = PlaybackSession(
            currentItem = playlist[index],
            playlist = playlist,
            currentIndex = index,
            sidecarSubtitles = emptyList(),
            startPositionMs = 0L,
            server = null,
            parentPath = channel.country
        )
    }

    fun toggleFavoriteIptvCountry(country: String) {
        val uri = "iptv-country://$country"
        viewModelScope.launch {
            val existing = db.favoriteDao().getByUri(uri)
            if (existing != null) {
                db.favoriteDao().deleteById(existing.id)
                showToast("Removed '$country' from Favorites")
            } else {
                db.favoriteDao().insert(
                    FavoriteEntity(
                        alias = "$country (IPTV)",
                        serverId = 0L,
                        path = country,
                        fullUri = uri,
                        protocol = "IPTV_COUNTRY",
                        isDirectory = true
                    )
                )
                showToast("Added '$country' to Favorites")
            }
        }
    }

    fun togglePinIptvCountryToTop(country: String) {
        viewModelScope.launch {
            val pinned = settingsRepo.togglePinnedIptvCountry(country)
            showToast(if (pinned) "Pinned '$country' to top" else "Unpinned '$country' from top")
        }
    }

    fun togglePinIptvChannelToTop(channel: IptvChannel) {
        viewModelScope.launch {
            val pinned = settingsRepo.togglePinnedIptvChannel(channel.streamUrl)
            showToast(if (pinned) "Pinned '${channel.name}' to top" else "Unpinned '${channel.name}' from top")
        }
    }

    fun toggleFavoriteIptvChannel(channel: IptvChannel) {
        viewModelScope.launch {
            val existing = db.favoriteDao().getByUri(channel.streamUrl)
            if (existing != null) {
                db.favoriteDao().deleteById(existing.id)
                showToast("Removed '${channel.name}' from Favorites")
            } else {
                db.favoriteDao().insert(
                    FavoriteEntity(
                        alias = channel.name,
                        serverId = 0L,
                        path = channel.country,
                        fullUri = channel.streamUrl,
                        protocol = NetworkProtocol.HTTP.name,
                        isDirectory = false
                    )
                )
                showToast("Pinned '${channel.name}' to Favorites")
            }
        }
    }

    fun addCustomIptvUrl(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            settingsRepo.addCustomIptvUrl(clean)
            latestSettings = latestSettings.copy(customIptvUrls = latestSettings.customIptvUrls + clean)
            iptvRepo.clearMemoryCache()
            showToast("Added M3U playlist — refreshing IPTV...")
            loadIptv(forceRefresh = true)
        }
    }

    fun startLanDiscovery() {
        lanDiscovery.startDiscovery()
    }

    fun stopLanDiscovery() {
        lanDiscovery.stopDiscovery()
    }

    fun rememberScrollIndex(index: Int) {
        val st = _browserState.value
        val srv = st.server ?: return
        scrollMemory[networkRepo.cacheKey(srv, st.currentPath, st.currentDirectUri)] = index
    }

    fun openDiscoveredDevice(device: DiscoveredDevice) {
        val transientServer = NetworkServer(
            id = 0L,
            name = device.name,
            protocol = device.protocol,
            host = device.host,
            port = device.port
        )
        openServer(transientServer, initialPath = "", initialDirectUri = device.uri)
    }

    fun openServer(server: NetworkServer, initialPath: String = "", initialDirectUri: String? = null) {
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

    fun openFavorite(favorite: FavoriteEntity) {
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

    fun openDirectory(item: NetworkFileItem, currentFocusedIndex: Int) {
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

    fun navigateUp(): Boolean {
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

    fun navigateToBreadcrumb(index: Int) {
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

    fun refreshCurrentDirectory() {
        loadCurrentDirectory(forceRefresh = true)
    }

    private fun loadCurrentDirectory(forceRefresh: Boolean) {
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

    fun cycleSortOrder() {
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

    fun toggleViewMode() {
        val next = if (_browserState.value.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
        _browserState.update { it.copy(viewMode = next) }
    }

    fun updateSearchQuery(query: String) {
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

    fun toggleFavoriteItem(item: NetworkFileItem) {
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

    fun togglePinCurrentFolder() {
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

    fun renameFavorite(favorite: FavoriteEntity, newAlias: String) {
        val trimmed = newAlias.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            db.favoriteDao().update(favorite.copy(alias = trimmed))
            showToast("Renamed favorite to '$trimmed'")
        }
    }

    fun removeFavorite(id: Long) {
        viewModelScope.launch {
            db.favoriteDao().deleteById(id)
            showToast("Removed from Favorites")
        }
    }

    // --- Servers ---

    fun saveServer(server: NetworkServer, onSaved: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val id = db.serverDao().upsert(ServerEntity.fromModel(server))
            showToast("Saved '${server.name}'")
            onSaved(id)
        }
    }

    fun deleteServer(serverId: Long) {
        viewModelScope.launch {
            db.serverDao().deleteById(serverId)
            showToast("Server deleted")
        }
    }

    suspend fun testServerConnection(server: NetworkServer): Result<String> =
        networkRepo.testConnection(server)

    // --- Playback ---

    fun playVideoFromBrowser(item: NetworkFileItem, forceStartFromBeginning: Boolean = false) {
        stopLanDiscovery()
        val state = _browserState.value
        val server = state.server
        val videoPlaylist = state.visibleItems.filter { it.isVideo }
        val index = videoPlaylist.indexOfFirst { it.fullUri == item.fullUri }.coerceAtLeast(0)
        val subtitles = if (server != null) {
            networkRepo.findSidecarSubtitles(server, state.currentPath, item.name)
        } else {
            emptyList()
        }

        viewModelScope.launch {
            val startPos = if (forceStartFromBeginning || settings.value.resumeMode == ResumeMode.OFF) {
                0L
            } else {
                val history = db.watchHistoryDao().getByUri(item.fullUri)
                if (history != null && !history.completed && history.positionMs > 5_000L) {
                    history.positionMs
                } else {
                    0L
                }
            }
            _playbackSession.value = PlaybackSession(
                currentItem = item,
                playlist = if (videoPlaylist.isEmpty()) listOf(item) else videoPlaylist,
                currentIndex = index,
                sidecarSubtitles = subtitles,
                startPositionMs = startPos,
                server = server,
                parentPath = state.currentPath
            )
        }
    }

    fun playFromHistory(entry: WatchHistoryEntity) {
        viewModelScope.launch {
            val server = db.serverDao().getById(entry.serverId)?.toModel()
            val item = NetworkFileItem(
                id = entry.uri,
                name = entry.title,
                path = entry.parentPath,
                fullUri = entry.uri,
                isDirectory = false,
                isVideo = true,
                protocol = server?.protocol ?: NetworkProtocol.SMB,
                serverId = entry.serverId
            )
            val startPos = if (!entry.completed && settings.value.resumeMode != ResumeMode.OFF) {
                entry.positionMs
            } else {
                0L
            }
            _playbackSession.value = PlaybackSession(
                currentItem = item,
                playlist = listOf(item),
                currentIndex = 0,
                sidecarSubtitles = emptyList(),
                startPositionMs = startPos,
                server = server,
                parentPath = entry.parentPath
            )
        }
    }

    fun playDirectUrl(url: String, title: String = "") {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        val resolvedTitle = title.ifBlank { cleanUrl.substringAfterLast('/').ifBlank { cleanUrl } }
        val item = NetworkFileItem(
            id = cleanUrl,
            name = resolvedTitle,
            path = "",
            fullUri = cleanUrl,
            isDirectory = false,
            isVideo = true,
            protocol = NetworkProtocol.HTTP,
            serverId = 0L
        )
        playDirectItem(item)
    }

    private fun playDirectItem(item: NetworkFileItem) {
        viewModelScope.launch {
            val history = db.watchHistoryDao().getByUri(item.fullUri)
            val startPos = if (history != null && !history.completed && settings.value.resumeMode != ResumeMode.OFF) {
                history.positionMs
            } else 0L
            _playbackSession.value = PlaybackSession(
                currentItem = item,
                playlist = listOf(item),
                currentIndex = 0,
                sidecarSubtitles = emptyList(),
                startPositionMs = startPos,
                server = null,
                parentPath = ""
            )
        }
    }

    fun playNextInPlaylist(): Boolean {
        val session = _playbackSession.value ?: return false
        val nextIdx = session.currentIndex + 1
        if (nextIdx >= session.playlist.size) return false
        val nextItem = session.playlist[nextIdx]
        if (session.server == null && _selectedSection.value == NavSection.IPTV && session.parentPath.isNotBlank()) {
            rememberIptvChannelIndex(session.parentPath, nextIdx)
        }
        val subtitles = session.server?.let {
            networkRepo.findSidecarSubtitles(it, session.parentPath, nextItem.name)
        } ?: emptyList()
        _playbackSession.value = session.copy(
            currentItem = nextItem,
            currentIndex = nextIdx,
            sidecarSubtitles = subtitles,
            startPositionMs = 0L
        )
        return true
    }

    fun playPreviousInPlaylist(): Boolean {
        val session = _playbackSession.value ?: return false
        val prevIdx = session.currentIndex - 1
        if (prevIdx < 0) return false
        val prevItem = session.playlist[prevIdx]
        if (session.server == null && _selectedSection.value == NavSection.IPTV && session.parentPath.isNotBlank()) {
            rememberIptvChannelIndex(session.parentPath, prevIdx)
        }
        val subtitles = session.server?.let {
            networkRepo.findSidecarSubtitles(it, session.parentPath, prevItem.name)
        } ?: emptyList()
        _playbackSession.value = session.copy(
            currentItem = prevItem,
            currentIndex = prevIdx,
            sidecarSubtitles = subtitles,
            startPositionMs = 0L
        )
        return true
    }

    fun saveWatchProgress(positionMs: Long, durationMs: Long) {
        val session = _playbackSession.value ?: return
        if (durationMs <= 0L) return
        val completed = (positionMs.toFloat() / durationMs.toFloat()) >= 0.93f
        viewModelScope.launch {
            db.watchHistoryDao().upsert(
                WatchHistoryEntity(
                    uri = session.currentItem.fullUri,
                    title = session.currentItem.name,
                    serverId = session.currentItem.serverId,
                    parentPath = session.parentPath,
                    positionMs = if (completed) 0L else positionMs,
                    durationMs = durationMs,
                    lastPlayedMs = System.currentTimeMillis(),
                    completed = completed
                )
            )
        }
    }

    fun openFolderFromHistory(entry: WatchHistoryEntity) {
        viewModelScope.launch {
            val parentUri = entry.uri.substringBeforeLast('/', "")
            val savedServer = if (entry.serverId > 0L) {
                db.serverDao().getById(entry.serverId)?.toModel()
            } else null

            if (savedServer != null) {
                openServer(savedServer, entry.parentPath, initialDirectUri = parentUri.ifBlank { null })
            } else {
                val parsed = android.net.Uri.parse(entry.uri)
                val host = parsed.host ?: "Network"
                val proto = when (parsed.scheme?.lowercase()) {
                    "ftp" -> NetworkProtocol.FTP
                    "sftp" -> NetworkProtocol.SFTP
                    "http", "https" -> NetworkProtocol.HTTP
                    "upnp" -> NetworkProtocol.UPNP
                    else -> NetworkProtocol.SMB
                }
                val transientServer = NetworkServer(
                    id = 0L,
                    name = host,
                    protocol = proto,
                    host = host,
                    port = if (parsed.port > 0) parsed.port else proto.defaultPort
                )
                openServer(transientServer, entry.parentPath, initialDirectUri = parentUri.ifBlank { null })
            }
        }
    }

    fun deleteFromHistory(entry: WatchHistoryEntity) {
        viewModelScope.launch {
            showToast("Deleting '${entry.title}'...")
            val savedServer = if (entry.serverId > 0L) {
                db.serverDao().getById(entry.serverId)?.toModel()
            } else null

            val parsed = android.net.Uri.parse(entry.uri)
            val server = savedServer ?: run {
                val host = parsed.host ?: ""
                val proto = when (parsed.scheme?.lowercase()) {
                    "ftp" -> NetworkProtocol.FTP
                    "sftp" -> NetworkProtocol.SFTP
                    "http", "https" -> NetworkProtocol.HTTP
                    "upnp" -> NetworkProtocol.UPNP
                    else -> NetworkProtocol.SMB
                }
                NetworkServer(
                    id = 0L,
                    name = host,
                    protocol = proto,
                    host = host,
                    port = if (parsed.port > 0) parsed.port else proto.defaultPort
                )
            }

            val relativeFilePath = if (entry.parentPath.isNotBlank()) {
                "${entry.parentPath.trimEnd('/')}/${entry.title}"
            } else {
                parsed.path?.trim('/') ?: entry.title
            }

            val item = NetworkFileItem(
                id = entry.uri,
                name = entry.title,
                path = relativeFilePath,
                fullUri = entry.uri,
                isDirectory = false,
                isVideo = true,
                protocol = server.protocol,
                serverId = server.id
            )

            val result = networkRepo.deleteItem(server, item)
            result.onSuccess {
                db.watchHistoryDao().deleteByUri(entry.uri)
                db.favoriteDao().deleteByUri(entry.uri)
                showToast("Deleted '${entry.title}'")
            }.onFailure { err ->
                showToast("Delete failed: ${err.message ?: "Permission denied or unsupported share"}")
            }
        }
    }

    fun deleteNetworkItem(item: NetworkFileItem) {
        val server = _browserState.value.server ?: return
        viewModelScope.launch {
            showToast("Deleting '${item.name}'...")
            val result = networkRepo.deleteItem(server, item)
            result.onSuccess {
                db.favoriteDao().deleteByUri(item.fullUri)
                db.watchHistoryDao().deleteByUri(item.fullUri)
                _browserState.update { state ->
                    val updatedRaw = state.rawItems.filterNot { it.id == item.id }
                    val updatedVisible = state.visibleItems.filterNot { it.id == item.id }
                    state.copy(rawItems = updatedRaw, visibleItems = updatedVisible)
                }
                showToast("Deleted '${item.name}'")
            }.onFailure { err ->
                showToast("Delete failed: ${err.message ?: "Permission denied or unsupported share"}")
            }
        }
    }

    fun markItemWatched(item: NetworkFileItem, watched: Boolean) {
        viewModelScope.launch {
            if (watched) {
                db.watchHistoryDao().upsert(
                    WatchHistoryEntity(
                        uri = item.fullUri,
                        title = item.name,
                        serverId = item.serverId,
                        parentPath = _browserState.value.currentPath,
                        positionMs = 0L,
                        durationMs = 1L,
                        lastPlayedMs = System.currentTimeMillis(),
                        completed = true
                    )
                )
            } else {
                db.watchHistoryDao().deleteByUri(item.fullUri)
            }
        }
    }

    fun closePlayer() {
        _playbackSession.value = null
    }

    // --- Settings ---

    fun setHwDecodingMode(mode: HwDecodingMode) = viewModelScope.launch { settingsRepo.setHwDecodingMode(mode) }
    fun setNetworkCacheMs(ms: Int) = viewModelScope.launch { settingsRepo.setNetworkCacheMs(ms) }
    fun setIptvBufferMs(ms: Int) = viewModelScope.launch { settingsRepo.setIptvBufferMs(ms) }
    fun setAudioPassthrough(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAudioPassthrough(enabled) }
    fun setSkipIntervalSeconds(sec: Int) = viewModelScope.launch { settingsRepo.setSkipIntervalSeconds(sec) }
    fun setResumeMode(mode: ResumeMode) = viewModelScope.launch { settingsRepo.setResumeMode(mode) }
    fun setAutoPlayNext(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAutoPlayNext(enabled) }
    fun setDefaultViewMode(mode: ViewMode) = viewModelScope.launch { settingsRepo.setDefaultViewMode(mode) }
    fun setDefaultSortOrder(order: SortOrder) = viewModelScope.launch { settingsRepo.setDefaultSortOrder(order) }
    fun setShowHiddenFiles(show: Boolean) = viewModelScope.launch { settingsRepo.setShowHiddenFiles(show) }
    fun setShowAlphabetOverlay(show: Boolean) = viewModelScope.launch { settingsRepo.setShowAlphabetOverlay(show) }
    fun setSharpeningLevel(level: SharpeningLevel) = viewModelScope.launch { settingsRepo.setSharpeningLevel(level) }
    fun setDebandingEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepo.setDebandingEnabled(enabled) }
    fun setColorPreset(preset: ColorPreset) = viewModelScope.launch { settingsRepo.setColorPreset(preset) }
    fun setDeinterlaceMode(mode: DeinterlaceMode) = viewModelScope.launch { settingsRepo.setDeinterlaceMode(mode) }
    fun setAutoFrameRateMatch(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAutoFrameRateMatch(enabled) }
    fun setPasswordProtectEnabled(enabled: Boolean) = viewModelScope.launch {
        latestSettings = latestSettings.copy(passwordProtectEnabled = enabled)
        settingsRepo.setPasswordProtectEnabled(enabled)
        if (!enabled) _isAppUnlocked.value = true
        showToast(if (enabled) "Password protection enabled" else "Password protection disabled")
    }
    fun setAppPassword(password: String) = viewModelScope.launch {
        val autoEnable = password.isNotBlank()
        latestSettings = latestSettings.copy(appPassword = password, passwordProtectEnabled = autoEnable)
        settingsRepo.setAppPassword(password)
        settingsRepo.setPasswordProtectEnabled(autoEnable)
        if (!autoEnable) _isAppUnlocked.value = true
        showToast(if (autoEnable) "Password saved & protection enabled" else "Password cleared & protection disabled")
    }
    fun tryUnlockApp(input: String): Boolean {
        val ok = input == latestSettings.appPassword
        if (ok) {
            _isAppUnlocked.value = true
        }
        return ok
    }
    fun lockAppIfProtected() {
        val s = latestSettings
        if (s.passwordProtectEnabled && s.appPassword.isNotBlank()) {
            _isAppUnlocked.value = false
        }
    }
    fun resetEnhancements() = viewModelScope.launch {
        settingsRepo.resetEnhancements()
        showToast("Video enhancements reset")
    }

    fun clearDirectoryCache() {
        networkRepo.clearCache()
        showToast("Directory cache cleared")
    }

    fun clearWatchHistory() {
        viewModelScope.launch {
            db.watchHistoryDao().clearAll()
            showToast("Watch history cleared")
        }
    }

    fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    fun clearToast() {
        _toastMessage.value = null
    }
}
