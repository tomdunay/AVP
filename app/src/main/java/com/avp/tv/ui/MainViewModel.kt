package com.avp.tv.ui

import com.avp.tv.i18n.str
import com.avp.tv.R
import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.avp.tv.AvpApplication
import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.data.db.ServerEntity
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.data.iptv.IptvCountryGroup
import com.avp.tv.data.iptv.IptvSource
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
import com.avp.tv.data.sync.SyncedSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class NavSection(@androidx.annotation.StringRes val labelRes: Int) {
    FAVORITES(R.string.nav_favorites),
    NETWORK(R.string.nav_network),
    RECENT(R.string.nav_recent),
    IPTV(R.string.nav_iptv),
    SETTINGS(R.string.nav_settings);

    val label: String get() = str(labelRes)

}

@Immutable
data class IptvUiState(
    /** Which IPTV menu entry is showing: the country lists, or one FAST service. */
    val source: IptvSource = IptvSource.COUNTRIES,
    val countries: List<IptvCountryGroup> = emptyList(),
    val selectedCountry: String? = null,
    val isLoading: Boolean = false,
    val isBackgroundUpdating: Boolean = false,
    val lastUpdatedMs: Long = 0L,
    val errorMessage: String? = null,
    val searchQuery: String = "",
    val savedChannelIndexByCountry: Map<String, Int> = emptyMap(),
    val selectedCategoryByCountry: Map<String, String?> = emptyMap(),
    val savedCountryGridIndex: Int = 0,
    val deadChannelUrls: Set<String> = emptySet(),
    val showHiddenChannels: Boolean = false,
    val isCheckingStreams: Boolean = false,
    val streamCheckCheckedCount: Int = 0,
    val streamCheckTotalCount: Int = 0
) {
    val totalChannels: Int
        get() = countries.sumOf { it.channels.size }

    val activeCountryGroup: IptvCountryGroup?
        get() = selectedCountry?.let { name -> countries.firstOrNull { it.country == name } }

    val activeSavedChannelIndex: Int
        get() = selectedCountry?.let { savedChannelIndexByCountry[it] } ?: 0

    val activeSelectedCategory: String?
        get() = selectedCountry?.let { selectedCategoryByCountry[it] }
}

@Immutable
data class BrowserStackEntry(
    val label: String,
    val path: String,
    val directUri: String? = null
)

@Immutable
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

@Immutable
data class PlaybackSession(
    val currentItem: NetworkFileItem,
    val playlist: List<NetworkFileItem>,
    val currentIndex: Int,
    val sidecarSubtitles: List<NetworkFileItem>,
    val startPositionMs: Long,
    val server: NetworkServer?,
    val parentPath: String,
    val parentDirectUri: String? = null,
    val isIptv: Boolean = false,
    val previousChannelItem: NetworkFileItem? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as AvpApplication
    private val db = app.database
    private val settingsRepo = app.settingsRepository
    private val networkRepo = app.networkRepository
    private val lanDiscovery = app.lanDiscoveryManager
    private val iptvRepo = app.iptvRepository
    private val syncManager = app.multiTvSyncManager

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        AppSettings()
    )

    @Volatile
    private var latestSettings: AppSettings = AppSettings()

    val servers: StateFlow<List<NetworkServer>> = db.serverDao().observeAll()
        .map { list -> list.map { it.toModel() } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favorites: StateFlow<List<FavoriteEntity>> = db.favoriteDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val watchHistory: StateFlow<List<WatchHistoryEntity>> = db.watchHistoryDao().observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val watchHistoryMap: StateFlow<Map<String, WatchHistoryEntity>> = watchHistory
        .map { list -> list.associateBy { it.uri } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val favoriteUris: StateFlow<Set<String>> = favorites
        .map { list -> list.map { it.fullUri }.toSet() }
        .flowOn(Dispatchers.Default)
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

    private val _isPipMode = MutableStateFlow(false)
    val isPipMode: StateFlow<Boolean> = _isPipMode.asStateFlow()

    private val _settingsLoaded = MutableStateFlow(false)
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded.asStateFlow()

    private val _isAppUnlocked = MutableStateFlow(false)
    val isAppUnlocked: StateFlow<Boolean> = _isAppUnlocked.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncStatusText = MutableStateFlow<String?>(null)
    val syncStatusText: StateFlow<String?> = _syncStatusText.asStateFlow()

    private val scrollMemory = object : LinkedHashMap<String, Int>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean = size > 256
    }
    private val deadChannelTimestamps = HashMap<String, Long>()
    private var loadJob: Job? = null
    private var filterJob: Job? = null
    private var iptvLoadJob: Job? = null
    private var iptvBgRefreshJob: Job? = null
    private var autoSyncJob: Job? = null
    private var pendingSyncAfterCurrent = false
    private var pendingSyncSilent = true
    private var streamCheckJob: Job? = null
    private var lastPlaybackSession: PlaybackSession? = null
    private var hasRunStartupSync = false

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val persistedDead = iptvRepo.loadPersistedDeadChannels()
            if (persistedDead.isNotEmpty()) {
                synchronized(deadChannelTimestamps) {
                    deadChannelTimestamps.putAll(persistedDead)
                }
                _iptvState.update { it.copy(deadChannelUrls = persistedDead.keys) }
            }
        }
        viewModelScope.launch {
            var lastShowHidden: Boolean? = null
            settingsRepo.settingsFlow.collect { s ->
                latestSettings = s
                if (!_settingsLoaded.value) {
                    _settingsLoaded.value = true
                    if (!s.passwordProtectEnabled || s.appPassword.isBlank()) {
                        _isAppUnlocked.value = true
                    }
                    if (s.customStartScreenEnabled) {
                        val target = NavSection.entries.firstOrNull { it.name == s.customStartScreen }
                            ?: NavSection.NETWORK
                        selectSection(target)
                    }
                    if (s.syncEnabled && !hasRunStartupSync) {
                        hasRunStartupSync = true
                        syncNow(silent = true)
                    }
                }
                val hiddenChanged = lastShowHidden != null && lastShowHidden != s.showHiddenFiles
                lastShowHidden = s.showHiddenFiles
                val curBrowser = _browserState.value
                if (hiddenChanged && curBrowser.rawItems.isNotEmpty()) {
                    val sorted = withContext(Dispatchers.Default) {
                        networkRepo.sortAndFilter(curBrowser.rawItems, curBrowser.sortOrder, s.showHiddenFiles, curBrowser.searchQuery)
                    }
                    _browserState.update { state ->
                        if (state.rawItems === curBrowser.rawItems) {
                            state.copy(visibleItems = sorted)
                        } else state
                    }
                } else if (curBrowser.server == null && (curBrowser.viewMode != s.defaultViewMode || curBrowser.sortOrder != s.defaultSortOrder)) {
                    _browserState.update { state ->
                        if (state.server == null) {
                            state.copy(viewMode = s.defaultViewMode, sortOrder = s.defaultSortOrder)
                        } else state
                    }
                }
            }
        }
    }

    private fun closeBrowser() {
        loadJob?.cancel()
        filterJob?.cancel()
        _browserState.update {
            it.copy(
                server = null,
                currentPath = "",
                currentDirectUri = null,
                navStack = emptyList(),
                rawItems = emptyList(),
                visibleItems = emptyList(),
                isLoading = false,
                isRefreshing = false,
                errorMessage = null
            )
        }
    }

    fun selectSection(section: NavSection) {
        _selectedSection.value = section
        // Close browser overlay when switching top-level rail sections
        if (_browserState.value.server != null) {
            closeBrowser()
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
            val cur = _iptvState.value
            if (cur.countries.isEmpty() && !cur.isLoading) {
                loadIptv(forceRefresh = false)
            } else if (cur.source == IptvSource.COUNTRIES && !cur.isLoading && !cur.isBackgroundUpdating) {
                viewModelScope.launch {
                    val latest = _iptvState.value
                    if (latest.source == IptvSource.COUNTRIES && !latest.isLoading && !latest.isBackgroundUpdating && iptvRepo.isCacheStale()) {
                        // Silent background auto-update when cache is >12 hours old
                        autoRefreshIptvInBackground()
                    }
                }
            }
        }
    }

    // --- IPTV ---

    /** Shows another IPTV menu entry (Countries or a FAST service), loading it on first use. */
    fun selectIptvSource(source: IptvSource) {
        val cur = _iptvState.value
        if (cur.source == source && (cur.countries.isNotEmpty() || cur.isLoading)) {
            if (cur.selectedCountry != null) selectIptvCountry(null)
            return
        }
        iptvLoadJob?.cancel()
        iptvBgRefreshJob?.cancel()
        cancelStreamCheck()
        _iptvState.update {
            it.copy(
                source = source,
                countries = emptyList(),
                selectedCountry = null,
                searchQuery = "",
                savedCountryGridIndex = 0,
                isLoading = false,
                isBackgroundUpdating = false,
                errorMessage = null
            )
        }
        loadIptv(forceRefresh = false)
    }

    fun loadIptv(forceRefresh: Boolean = false) {
        val source = _iptvState.value.source
        iptvLoadJob?.cancel()
        if (forceRefresh || source != IptvSource.COUNTRIES) {
            iptvBgRefreshJob?.cancel()
        }
        iptvLoadJob = viewModelScope.launch {
            val hasExisting = _iptvState.value.countries.isNotEmpty()
            _iptvState.update {
                it.copy(
                    isLoading = !hasExisting,
                    isBackgroundUpdating = hasExisting,
                    errorMessage = null
                )
            }
            val result = if (source == IptvSource.COUNTRIES) {
                iptvRepo.loadCountryGroups(
                    customUrls = latestSettings.customIptvUrls,
                    forceRefresh = forceRefresh
                )
            } else {
                iptvRepo.loadSourceGroups(source, forceRefresh)
            }
            // The user may have switched to another source while this one was loading
            if (_iptvState.value.source != source) return@launch
            if (source != IptvSource.COUNTRIES) {
                result.onSuccess { groups ->
                    _iptvState.update {
                        it.copy(countries = groups, isLoading = false, isBackgroundUpdating = false, errorMessage = null)
                    }
                }.onFailure { err ->
                    _iptvState.update {
                        it.copy(isLoading = false, isBackgroundUpdating = false, errorMessage = err.message ?: str(R.string.err_load_iptv))
                    }
                }
                return@launch
            }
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
                        errorMessage = err.message ?: str(R.string.err_load_iptv)
                    )
                }
            }
        }
    }

    private fun autoRefreshIptvInBackground() {
        if (_iptvState.value.source != IptvSource.COUNTRIES) return
        iptvBgRefreshJob?.cancel()
        iptvBgRefreshJob = viewModelScope.launch {
            _iptvState.update {
                if (it.source == IptvSource.COUNTRIES) it.copy(isBackgroundUpdating = true) else it
            }
            val result = iptvRepo.loadCountryGroups(
                customUrls = latestSettings.customIptvUrls,
                forceRefresh = true
            )
            result.onSuccess { groups ->
                _iptvState.update {
                    if (it.source != IptvSource.COUNTRIES) return@update it
                    it.copy(
                        countries = groups,
                        isBackgroundUpdating = false,
                        lastUpdatedMs = iptvRepo.lastUpdatedMs
                    )
                }
            }.onFailure {
                _iptvState.update {
                    if (it.source == IptvSource.COUNTRIES) it.copy(isBackgroundUpdating = false) else it
                }
            }
        }
    }

    fun selectIptvCountry(country: String?, fromGridIndex: Int? = null) {
        cancelStreamCheck()
        _iptvState.update {
            it.copy(
                selectedCountry = country,
                searchQuery = "",
                savedCountryGridIndex = fromGridIndex ?: it.savedCountryGridIndex
            )
        }
    }

    fun cancelStreamCheck() {
        streamCheckJob?.cancel()
        streamCheckJob = null
        if (_iptvState.value.isCheckingStreams) {
            _iptvState.update {
                it.copy(
                    isCheckingStreams = false,
                    streamCheckCheckedCount = 0,
                    streamCheckTotalCount = 0
                )
            }
        }
    }

    fun checkActiveCountryStreams() {
        if (_iptvState.value.isCheckingStreams) {
            cancelStreamCheck()
            showToast(str(R.string.stream_check_cancelled))
            return
        }
        val group = _iptvState.value.activeCountryGroup ?: return
        val hidden = latestSettings.hiddenIptvChannels
        val targets = group.channels.filter { it.streamUrl !in hidden }
        if (targets.isEmpty()) {
            showToast(str(R.string.no_visible_channels))
            return
        }

        streamCheckJob?.cancel()
        streamCheckJob = viewModelScope.launch {
            val total = targets.size
            val checkedCounter = AtomicInteger(0)
            val aliveUrls = Collections.synchronizedSet(HashSet<String>())
            val deadUrls = Collections.synchronizedSet(HashSet<String>())
            val semaphore = Semaphore(permits = 10)

            _iptvState.update {
                it.copy(
                    isCheckingStreams = true,
                    streamCheckCheckedCount = 0,
                    streamCheckTotalCount = total
                )
            }

            val lastFlushMs = java.util.concurrent.atomic.AtomicLong(0L)
            try {
                coroutineScope {
                    targets.map { channel ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                val alive = iptvRepo.probeStreamAlive(channel.streamUrl)
                                if (alive) {
                                    aliveUrls.add(channel.streamUrl)
                                } else {
                                    deadUrls.add(channel.streamUrl)
                                }
                                val done = checkedCounter.incrementAndGet()
                                val nowMs = android.os.SystemClock.elapsedRealtime()
                                val prevFlush = lastFlushMs.get()
                                if (done == total || (nowMs - prevFlush >= 450L && lastFlushMs.compareAndSet(prevFlush, nowMs))) {
                                    val deadSnapshot = synchronized(deadUrls) { deadUrls.toSet() }
                                    val aliveSnapshot = synchronized(aliveUrls) { aliveUrls.toSet() }
                                    _iptvState.update { st ->
                                        st.copy(
                                            streamCheckCheckedCount = done,
                                            deadChannelUrls = (st.deadChannelUrls - aliveSnapshot) + deadSnapshot
                                        )
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }

                val finalDead = synchronized(deadUrls) { deadUrls.toSet() }
                val finalAlive = synchronized(aliveUrls) { aliveUrls.toSet() }
                val now = System.currentTimeMillis()
                val cutoff = now - 24L * 60L * 60L * 1000L
                val persistedSnapshot = synchronized(deadChannelTimestamps) {
                    deadChannelTimestamps.entries.removeAll { it.value < cutoff }
                    finalAlive.forEach { deadChannelTimestamps.remove(it) }
                    finalDead.forEach { deadChannelTimestamps[it] = now }
                    HashMap(deadChannelTimestamps)
                }
                withContext(Dispatchers.IO) {
                    iptvRepo.savePersistedDeadChannels(persistedSnapshot)
                }
                _iptvState.update { st ->
                    st.copy(
                        isCheckingStreams = false,
                        streamCheckCheckedCount = total,
                        streamCheckTotalCount = total,
                        deadChannelUrls = persistedSnapshot.keys
                    )
                }
                showToast(str(R.string.checked_streams, total, finalAlive.size, finalDead.size))
            } finally {
                if (_iptvState.value.isCheckingStreams) {
                    _iptvState.update { it.copy(isCheckingStreams = false) }
                }
            }
        }
    }

    fun hideOfflineChannelsInActiveCountry() {
        val group = _iptvState.value.activeCountryGroup ?: return
        val dead = _iptvState.value.deadChannelUrls
        val toHide = group.channels
            .map { it.streamUrl }
            .filter { it in dead && it !in latestSettings.hiddenIptvChannels }
        if (toHide.isEmpty()) return
        viewModelScope.launch {
            settingsRepo.hideIptvChannels(toHide)
            syncManager.recordSetChange(SyncedSet.HIDDEN_CHANNELS, toHide, present = true)
            showToast(str(R.string.hid_offline, toHide.size))
            scheduleBackgroundSync()
        }
    }

    fun reportDeadIptvChannel(streamUrl: String) {
        if (streamUrl.isBlank()) return
        val snapshot = synchronized(deadChannelTimestamps) {
            deadChannelTimestamps[streamUrl] = System.currentTimeMillis()
            HashMap(deadChannelTimestamps)
        }
        _iptvState.update { it.copy(deadChannelUrls = snapshot.keys) }
        viewModelScope.launch(Dispatchers.IO) {
            iptvRepo.savePersistedDeadChannels(snapshot)
        }
    }

    fun toggleHideIptvChannel(channel: IptvChannel) {
        viewModelScope.launch {
            val hidden = settingsRepo.toggleHiddenIptvChannel(channel.streamUrl)
            syncManager.recordSetChange(SyncedSet.HIDDEN_CHANNELS, listOf(channel.streamUrl), present = hidden)
            showToast(if (hidden) str(R.string.hidden_name, channel.name) else str(R.string.unhidden_name, channel.name))
            scheduleBackgroundSync()
        }
    }

    fun toggleShowHiddenIptvChannels() {
        _iptvState.update { it.copy(showHiddenChannels = !it.showHiddenChannels) }
    }

    fun unhideAllIptvChannels() {
        viewModelScope.launch {
            val previouslyHidden = settingsRepo.unhideAllIptvChannels()
            syncManager.recordSetChange(SyncedSet.HIDDEN_CHANNELS, previouslyHidden, present = false)
            _iptvState.update { it.copy(showHiddenChannels = false) }
            showToast(str(R.string.hidden_restored))
            scheduleBackgroundSync()
        }
    }

    fun rememberIptvChannelIndex(country: String, index: Int) {
        _iptvState.update {
            it.copy(savedChannelIndexByCountry = it.savedChannelIndexByCountry + (country to index))
        }
    }

    fun selectIptvCategory(category: String?) {
        val country = _iptvState.value.selectedCountry ?: return
        _iptvState.update {
            it.copy(
                selectedCategoryByCountry = it.selectedCategoryByCountry + (country to category),
                savedChannelIndexByCountry = it.savedChannelIndexByCountry + (country to 0)
            )
        }
    }

    fun updateIptvSearch(query: String) {
        _iptvState.update { it.copy(searchQuery = query) }
    }

    fun playIptvChannel(channel: IptvChannel, siblingChannels: List<IptvChannel>, clickedIndex: Int) {
        stopLanDiscovery()
        cancelStreamCheck()
        if (_iptvState.value.selectedCountry == channel.country) {
            rememberIptvChannelIndex(channel.country, clickedIndex)
        }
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
        val prev = _playbackSession.value?.takeIf { it.isIptv }?.currentItem
        _playbackSession.value = PlaybackSession(
            currentItem = playlist[index],
            playlist = playlist,
            currentIndex = index,
            sidecarSubtitles = emptyList(),
            startPositionMs = 0L,
            server = null,
            parentPath = channel.country,
            isIptv = true,
            previousChannelItem = prev?.takeIf { it.fullUri != channel.streamUrl }
        )
    }

    fun jumpToLastChannel(): Boolean {
        val session = _playbackSession.value ?: return false
        val prev = session.previousChannelItem ?: return false
        val prevIdx = session.playlist.indexOfFirst { it.fullUri == prev.fullUri }
        val targetIdx = if (prevIdx >= 0) prevIdx else session.currentIndex
        if (session.isIptv && session.parentPath.isNotBlank() && prevIdx >= 0) {
            rememberIptvChannelIndex(session.parentPath, prevIdx)
        }
        _playbackSession.value = session.copy(
            currentItem = prev,
            currentIndex = targetIdx,
            startPositionMs = 0L,
            previousChannelItem = session.currentItem
        )
        return true
    }

    fun toggleFavoriteIptvCountry(country: String) {
        val uri = "iptv-country://$country"
        viewModelScope.launch {
            val existing = db.favoriteDao().getByUri(uri)
            if (existing != null) {
                db.favoriteDao().deleteById(existing.id)
                syncManager.recordFavoriteDeleted(uri)
                showToast(str(R.string.removed_from_favorites, country))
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
                syncManager.recordFavoriteAdded(uri)
                showToast(str(R.string.added_to_favorites, country))
            }
            scheduleBackgroundSync()
        }
    }

    fun togglePinIptvCountryToTop(country: String) {
        viewModelScope.launch {
            val pinned = settingsRepo.togglePinnedIptvCountry(country)
            syncManager.recordSetChange(SyncedSet.PINNED_COUNTRIES, listOf(country), present = pinned)
            showToast(if (pinned) str(R.string.pinned_to_top_name, country) else str(R.string.unpinned_from_top_name, country))
            scheduleBackgroundSync()
        }
    }

    fun togglePinIptvChannelToTop(channel: IptvChannel) {
        viewModelScope.launch {
            val pinned = settingsRepo.togglePinnedIptvChannel(channel.streamUrl)
            syncManager.recordSetChange(SyncedSet.PINNED_CHANNELS, listOf(channel.streamUrl), present = pinned)
            showToast(if (pinned) str(R.string.pinned_to_top_name, channel.name) else str(R.string.unpinned_from_top_name, channel.name))
            scheduleBackgroundSync()
        }
    }

    fun toggleFavoriteIptvChannel(channel: IptvChannel) {
        viewModelScope.launch {
            val existing = db.favoriteDao().getByUri(channel.streamUrl)
            if (existing != null) {
                db.favoriteDao().deleteById(existing.id)
                syncManager.recordFavoriteDeleted(channel.streamUrl)
                showToast(str(R.string.removed_from_favorites, channel.name))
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
                syncManager.recordFavoriteAdded(channel.streamUrl)
                showToast(str(R.string.pinned_to_favorites_name, channel.name))
            }
            scheduleBackgroundSync()
        }
    }

    fun addCustomIptvUrl(url: String) {
        val clean = url.trim()
        val parsed = runCatching { android.net.Uri.parse(clean) }.getOrNull()
        val validScheme = parsed?.scheme?.lowercase() in setOf("http", "https")
        if (clean.isBlank() || !validScheme || parsed?.host.isNullOrBlank()) {
            showToast(str(R.string.err_download_iptv))
            return
        }
        viewModelScope.launch {
            settingsRepo.addCustomIptvUrl(clean)
            syncManager.recordSetChange(SyncedSet.CUSTOM_URLS, listOf(clean), present = true)
            latestSettings = latestSettings.copy(customIptvUrls = latestSettings.customIptvUrls + clean)
            iptvRepo.clearMemoryCache()
            showToast(str(R.string.added_m3u))
            if (_iptvState.value.source != IptvSource.COUNTRIES) {
                selectIptvSource(IptvSource.COUNTRIES)
            } else {
                loadIptv(forceRefresh = true)
            }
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
                stopLanDiscovery()
                closeBrowser()
                _selectedSection.value = NavSection.IPTV
                val favSource = IptvSource.forGroupKey(country)
                if (_iptvState.value.source != favSource) {
                    selectIptvSource(favSource)
                } else if (_iptvState.value.countries.isEmpty() && !_iptvState.value.isLoading) {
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
            closeBrowser()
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
        filterJob?.cancel()
        loadJob = viewModelScope.launch {
            val cachedEntry = networkRepo.getCachedEntry(server, path, directUri)
            val cacheAgeMs = cachedEntry?.let { System.currentTimeMillis() - it.timestampMs } ?: Long.MAX_VALUE
            val isFreshCache = cachedEntry != null && cachedEntry.items.isNotEmpty() && cacheAgeMs < 5 * 60_000L

            // Instant <5ms load for any recently visited folder — ZERO redundant network/MediaBrowser call!
            if (isFreshCache && !forceRefresh) {
                val sorted = withContext(Dispatchers.Default) {
                    networkRepo.sortAndFilter(cachedEntry!!.items, _browserState.value.sortOrder, showHidden, _browserState.value.searchQuery)
                }
                _browserState.update { cur ->
                    if (cur.server?.id == server.id && cur.currentPath == path && cur.currentDirectUri == directUri) {
                        cur.copy(
                            rawItems = cachedEntry!!.items,
                            visibleItems = sorted,
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = null,
                            initialScrollIndex = savedIndex
                        )
                    } else cur
                }
                return@launch
            }

            val needsFullLoad = cachedEntry == null || cachedEntry.items.isEmpty()
            val staleSorted = if (!needsFullLoad) {
                withContext(Dispatchers.Default) {
                    networkRepo.sortAndFilter(cachedEntry!!.items, _browserState.value.sortOrder, showHidden, _browserState.value.searchQuery)
                }
            } else {
                emptyList()
            }
            _browserState.update { cur ->
                if (cur.server?.id == server.id && cur.currentPath == path && cur.currentDirectUri == directUri) {
                    cur.copy(
                        rawItems = if (needsFullLoad) emptyList() else cachedEntry!!.items,
                        visibleItems = staleSorted,
                        isLoading = needsFullLoad,
                        isRefreshing = !needsFullLoad,
                        errorMessage = null,
                        initialScrollIndex = savedIndex
                    )
                } else cur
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
                            errorMessage = err.message ?: str(R.string.err_open_location)
                        )
                    } else cur
                }
            }
        }
    }

    fun cycleSortOrder() {
        val snapshot = _browserState.value
        val nextIdx = (snapshot.sortOrder.ordinal + 1) % SortOrder.entries.size
        val next = SortOrder.entries[nextIdx]
        _browserState.update { it.copy(sortOrder = next) }
        filterJob?.cancel()
        val expectedServerId = snapshot.server?.id
        val expectedPath = snapshot.currentPath
        val expectedDirectUri = snapshot.currentDirectUri
        val items = snapshot.rawItems
        val query = snapshot.searchQuery
        val showHidden = settings.value.showHiddenFiles
        filterJob = viewModelScope.launch {
            val sorted = withContext(Dispatchers.Default) {
                networkRepo.sortAndFilter(items, next, showHidden, query)
            }
            _browserState.update { cur ->
                if (cur.server?.id == expectedServerId &&
                    cur.currentPath == expectedPath &&
                    cur.currentDirectUri == expectedDirectUri &&
                    cur.rawItems === items
                ) {
                    cur.copy(visibleItems = sorted)
                } else {
                    cur
                }
            }
        }
    }

    fun toggleViewMode() {
        val next = if (_browserState.value.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
        _browserState.update { it.copy(viewMode = next) }
    }

    fun updateSearchQuery(query: String) {
        val snapshot = _browserState.value
        _browserState.update { it.copy(searchQuery = query) }
        filterJob?.cancel()
        val expectedServerId = snapshot.server?.id
        val expectedPath = snapshot.currentPath
        val expectedDirectUri = snapshot.currentDirectUri
        val items = snapshot.rawItems
        val order = snapshot.sortOrder
        val showHidden = settings.value.showHiddenFiles
        filterJob = viewModelScope.launch {
            val sorted = withContext(Dispatchers.Default) {
                networkRepo.sortAndFilter(items, order, showHidden, query)
            }
            _browserState.update { cur ->
                if (cur.server?.id == expectedServerId &&
                    cur.currentPath == expectedPath &&
                    cur.currentDirectUri == expectedDirectUri &&
                    cur.rawItems === items &&
                    cur.searchQuery == query
                ) {
                    cur.copy(visibleItems = sorted)
                } else {
                    cur
                }
            }
        }
    }

    // --- Favorites ---

    fun toggleFavoriteItem(item: NetworkFileItem) {
        viewModelScope.launch {
            val existing = db.favoriteDao().getByUri(item.fullUri)
            if (existing != null) {
                db.favoriteDao().deleteById(existing.id)
                syncManager.recordFavoriteDeleted(existing.fullUri)
                showToast(str(R.string.removed_from_favorites, existing.alias))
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
                syncManager.recordFavoriteAdded(item.fullUri)
                showToast(str(R.string.pinned_to_favorites_name, item.name))
            }
            scheduleBackgroundSync()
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
                syncManager.recordFavoriteDeleted(existing.fullUri)
                showToast(str(R.string.removed_from_favorites, existing.alias))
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
                syncManager.recordFavoriteAdded(uri)
                showToast(str(R.string.pinned_to_favorites_name, defaultAlias))
            }
            scheduleBackgroundSync()
        }
    }

    fun renameFavorite(favorite: FavoriteEntity, newAlias: String) {
        val trimmed = newAlias.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            db.favoriteDao().update(favorite.copy(alias = trimmed, updatedAtMs = System.currentTimeMillis()))
            showToast(str(R.string.renamed_favorite, trimmed))
            scheduleBackgroundSync()
        }
    }

    fun removeFavorite(id: Long) {
        viewModelScope.launch {
            val targetUri = favorites.value.firstOrNull { it.id == id }?.fullUri
            db.favoriteDao().deleteById(id)
            if (targetUri != null) {
                syncManager.recordFavoriteDeleted(targetUri)
            }
            showToast(str(R.string.removed_from_favorites_plain))
            scheduleBackgroundSync()
        }
    }

    // --- Servers ---

    fun saveServer(server: NetworkServer, onSaved: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val id = db.serverDao().upsert(ServerEntity.fromModel(server))
            networkRepo.clearCache()
            com.avp.tv.data.network.NetBiosResolver.invalidate(server.host)
            showToast(str(R.string.saved_name, server.name))
            onSaved(id)
        }
    }

    fun deleteServer(serverId: Long) {
        viewModelScope.launch {
            db.serverDao().deleteById(serverId)
            networkRepo.clearCache()
            showToast(str(R.string.server_deleted))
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
            networkRepo.findSidecarSubtitles(server, state.currentPath, item.name, state.currentDirectUri)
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
            val newSession = PlaybackSession(
                currentItem = item,
                playlist = if (videoPlaylist.isEmpty()) listOf(item) else videoPlaylist,
                currentIndex = index,
                sidecarSubtitles = subtitles,
                startPositionMs = startPos,
                server = server,
                parentPath = state.currentPath,
                parentDirectUri = state.currentDirectUri
            )
            lastPlaybackSession = newSession
            _playbackSession.value = newSession
        }
    }

    private fun inferProtocolFromUri(uri: String): NetworkProtocol = when (android.net.Uri.parse(uri).scheme?.lowercase()) {
        "ftp" -> NetworkProtocol.FTP
        "sftp" -> NetworkProtocol.SFTP
        "http", "https", "rtsp", "rtmp" -> NetworkProtocol.HTTP
        "upnp" -> NetworkProtocol.UPNP
        else -> NetworkProtocol.SMB
    }

    private fun isStreamUri(uri: String): Boolean =
        uri.startsWith("http://", ignoreCase = true) ||
            uri.startsWith("https://", ignoreCase = true) ||
            uri.startsWith("rtsp://", ignoreCase = true) ||
            uri.startsWith("rtmp://", ignoreCase = true)

    fun playFromHistory(entry: WatchHistoryEntity) {
        stopLanDiscovery()
        viewModelScope.launch {
            val server = if (entry.serverId > 0L) db.serverDao().getById(entry.serverId)?.toModel() else null
            val isLiveIptv = server == null && isStreamUri(entry.uri)
            val item = NetworkFileItem(
                id = entry.uri,
                name = entry.title,
                path = entry.parentPath,
                fullUri = entry.uri,
                isDirectory = false,
                isVideo = true,
                protocol = server?.protocol ?: inferProtocolFromUri(entry.uri),
                serverId = entry.serverId
            )
            val startPos = if (!isLiveIptv && !entry.completed && settings.value.resumeMode != ResumeMode.OFF) {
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
                parentPath = entry.parentPath,
                isIptv = isLiveIptv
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
        stopLanDiscovery()
        viewModelScope.launch {
            val isLiveIptv = isStreamUri(item.fullUri)
            val history = if (!isLiveIptv) db.watchHistoryDao().getByUri(item.fullUri) else null
            val startPos = if (!isLiveIptv && history != null && !history.completed && settings.value.resumeMode != ResumeMode.OFF) {
                history.positionMs
            } else 0L
            _playbackSession.value = PlaybackSession(
                currentItem = item,
                playlist = listOf(item),
                currentIndex = 0,
                sidecarSubtitles = emptyList(),
                startPositionMs = startPos,
                server = null,
                parentPath = "",
                isIptv = isLiveIptv
            )
        }
    }

    fun playNextInPlaylist(): Boolean {
        val session = _playbackSession.value ?: return false
        val nextIdx = session.currentIndex + 1
        if (nextIdx >= session.playlist.size) return false
        val nextItem = session.playlist[nextIdx]
        if (session.server == null && _selectedSection.value == NavSection.IPTV &&
            session.parentPath.isNotBlank() && _iptvState.value.selectedCountry == session.parentPath
        ) {
            rememberIptvChannelIndex(session.parentPath, nextIdx)
        }
        val subtitles = session.server?.let {
            networkRepo.findSidecarSubtitles(it, session.parentPath, nextItem.name, session.parentDirectUri)
        } ?: emptyList()
        val updated = session.copy(
            currentItem = nextItem,
            currentIndex = nextIdx,
            sidecarSubtitles = subtitles,
            startPositionMs = 0L,
            previousChannelItem = session.currentItem
        )
        lastPlaybackSession = updated
        _playbackSession.value = updated
        return true
    }

    fun playPreviousInPlaylist(): Boolean {
        val session = _playbackSession.value ?: return false
        val prevIdx = session.currentIndex - 1
        if (prevIdx < 0) return false
        val prevItem = session.playlist[prevIdx]
        if (session.server == null && _selectedSection.value == NavSection.IPTV &&
            session.parentPath.isNotBlank() && _iptvState.value.selectedCountry == session.parentPath
        ) {
            rememberIptvChannelIndex(session.parentPath, prevIdx)
        }
        val subtitles = session.server?.let {
            networkRepo.findSidecarSubtitles(it, session.parentPath, prevItem.name, session.parentDirectUri)
        } ?: emptyList()
        val updated = session.copy(
            currentItem = prevItem,
            currentIndex = prevIdx,
            sidecarSubtitles = subtitles,
            startPositionMs = 0L,
            previousChannelItem = session.currentItem
        )
        lastPlaybackSession = updated
        _playbackSession.value = updated
        return true
    }

    fun saveWatchProgress(positionMs: Long, durationMs: Long) {
        val session = _playbackSession.value ?: lastPlaybackSession ?: return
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
            syncManager.recordWatchHistoryUpdated(session.currentItem.fullUri)
        }
    }

    fun openFolderFromHistory(entry: WatchHistoryEntity) {
        viewModelScope.launch {
            // If this is an IPTV / FAST stream entry, open its IPTV group instead of a broken HTTP browser
            if (entry.serverId <= 0L && isStreamUri(entry.uri)) {
                if (entry.parentPath.isNotBlank()) {
                    stopLanDiscovery()
                    closeBrowser()
                    _selectedSection.value = NavSection.IPTV
                    val src = IptvSource.forGroupKey(entry.parentPath)
                    if (_iptvState.value.source != src) {
                        selectIptvSource(src)
                    } else if (_iptvState.value.countries.isEmpty() && !_iptvState.value.isLoading) {
                        loadIptv(forceRefresh = false)
                    }
                    selectIptvCountry(entry.parentPath)
                }
                return@launch
            }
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

    fun removeFromHistory(entry: WatchHistoryEntity) {
        viewModelScope.launch {
            db.watchHistoryDao().deleteByUri(entry.uri)
            syncManager.recordWatchHistoryDeleted(entry.uri)
            scheduleBackgroundSync()
            showToast(str(R.string.removed_from_continue, entry.title))
        }
    }

    fun deleteFromHistory(entry: WatchHistoryEntity) {
        viewModelScope.launch {
            showToast(str(R.string.deleting_name, entry.title))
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

            val uriPath = parsed.path?.trim('/')?.takeIf { it.isNotBlank() }
            val rawRelativePath = uriPath ?: if (entry.parentPath.isNotBlank()) {
                "${entry.parentPath.trimEnd('/')}/${entry.title}"
            } else {
                entry.title
            }
            val relativeFilePath = if (server.shareName.isNotBlank() &&
                rawRelativePath.startsWith("${server.shareName.trim('/')}/", ignoreCase = true)
            ) {
                rawRelativePath.substring(server.shareName.trim('/').length + 1)
            } else {
                rawRelativePath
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
                syncManager.recordWatchHistoryDeleted(entry.uri)
                db.favoriteDao().deleteByUri(entry.uri)
                syncManager.recordFavoriteDeleted(entry.uri)
                if (_browserState.value.server != null) {
                    refreshCurrentDirectory()
                }
                scheduleBackgroundSync()
                showToast(str(R.string.deleted_name, entry.title))
            }.onFailure { err ->
                showToast(str(R.string.delete_failed, err.message ?: str(R.string.delete_failed_default)))
            }
        }
    }

    fun deleteNetworkItem(item: NetworkFileItem) {
        val server = _browserState.value.server ?: return
        viewModelScope.launch {
            showToast(str(R.string.deleting_name, item.name))
            val result = networkRepo.deleteItem(server, item)
            result.onSuccess {
                db.favoriteDao().deleteByUri(item.fullUri)
                db.watchHistoryDao().deleteByUri(item.fullUri)
                syncManager.recordFavoriteDeleted(item.fullUri)
                syncManager.recordWatchHistoryDeleted(item.fullUri)
                _browserState.update { state ->
                    val updatedRaw = state.rawItems.filterNot { it.id == item.id || it.fullUri == item.fullUri }
                    val updatedVisible = state.visibleItems.filterNot { it.id == item.id || it.fullUri == item.fullUri }
                    state.copy(rawItems = updatedRaw, visibleItems = updatedVisible)
                }
                refreshCurrentDirectory()
                scheduleBackgroundSync()
                showToast(str(R.string.deleted_name, item.name))
            }.onFailure { err ->
                showToast(str(R.string.delete_failed, err.message ?: str(R.string.delete_failed_default)))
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
                syncManager.recordWatchHistoryUpdated(item.fullUri)
            } else {
                db.watchHistoryDao().deleteByUri(item.fullUri)
                syncManager.recordWatchHistoryDeleted(item.fullUri)
            }
            scheduleBackgroundSync()
        }
    }

    fun enterPipMode() {
        if (_playbackSession.value != null) {
            _isPipMode.value = true
        }
    }

    fun exitPipMode() {
        _isPipMode.value = false
    }

    fun closePlayer() {
        _isPipMode.value = false
        _playbackSession.value?.let { lastPlaybackSession = it }
        _playbackSession.value = null
        scheduleBackgroundSync()
    }

    override fun onCleared() {
        super.onCleared()
        stopLanDiscovery()
    }

    // --- Multi-TV Sync ---

    fun setSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            latestSettings = latestSettings.copy(syncEnabled = enabled)
            settingsRepo.setSyncEnabled(enabled)
            if (enabled) {
                syncNow(silent = false)
            } else {
                _syncStatusText.value = str(R.string.sync_disabled)
                showToast(str(R.string.multi_tv_sync_disabled))
            }
        }
    }

    fun setSyncTarget(serverId: Long, folderPath: String) {
        viewModelScope.launch {
            val clean = folderPath.trim().trim('/', '\\')
            latestSettings = latestSettings.copy(syncServerId = serverId, syncFolderPath = clean)
            settingsRepo.setSyncTarget(serverId, clean)
            showToast(str(R.string.sync_folder_updated))
            if (latestSettings.syncEnabled) {
                syncNow(silent = false)
            }
        }
    }

    suspend fun browseSyncSubfolders(
        server: NetworkServer,
        relativePath: String,
        directUri: String? = null
    ): Result<List<NetworkFileItem>> = withContext(Dispatchers.IO) {
        val result = networkRepo.listDirectory(server, relativePath, directUri = directUri, forceRefresh = false)
        result.map { items ->
            items.filter { it.isDirectory }
                .sortedWith { a, b -> FileFormatUtils.naturalCompare(a.name, b.name) }
        }
    }

    fun selectSyncFolder(server: NetworkServer, folderPath: String) {
        viewModelScope.launch {
            val resolvedServerId = if (server.id > 0L) {
                server.id
            } else {
                val existing = db.serverDao().getAll().firstOrNull {
                    it.protocol == NetworkProtocol.SMB.name &&
                        it.host.equals(server.host, ignoreCase = true)
                }
                existing?.id ?: db.serverDao().upsert(ServerEntity.fromModel(server.copy(id = 0L)))
            }
            val clean = folderPath.trim().trim('/', '\\')
            latestSettings = latestSettings.copy(syncServerId = resolvedServerId, syncFolderPath = clean)
            settingsRepo.setSyncTarget(resolvedServerId, clean)
            showToast(str(R.string.sync_folder_set_to, server.name, clean.ifBlank { server.shareName }))
            if (latestSettings.syncEnabled) {
                syncNow(silent = false)
            }
        }
    }

    fun syncNow(silent: Boolean = false) {
        if (!_isSyncing.compareAndSet(false, true)) {
            // Queue a follow-up sync so explicit target changes aren't dropped during a background sync
            pendingSyncAfterCurrent = true
            if (!silent) pendingSyncSilent = false
            return
        }
        viewModelScope.launch {
            try {
                _syncStatusText.value = str(R.string.syncing)
                val result = syncManager.syncNow(latestSettings)
                result.onSuccess { summary ->
                    val msg = str(R.string.sync_done, summary.watchHistoryCount, summary.favoritesCount, summary.pinnedCount, summary.serverName)
                    _syncStatusText.value = msg
                    if (!silent) showToast(msg)
                }.onFailure { err ->
                    val msg = str(R.string.sync_failed, err.message ?: str(R.string.sync_failed_default))
                    _syncStatusText.value = msg
                    if (!silent) showToast(msg)
                }
            } finally {
                _isSyncing.value = false
                if (pendingSyncAfterCurrent) {
                    val runSilent = pendingSyncSilent
                    pendingSyncAfterCurrent = false
                    pendingSyncSilent = true
                    syncNow(silent = runSilent)
                }
            }
        }
    }

    private fun scheduleBackgroundSync() {
        if (!latestSettings.syncEnabled) return
        autoSyncJob?.cancel()
        autoSyncJob = viewModelScope.launch {
            delay(3_000L)
            syncNow(silent = true)
        }
    }

    // --- Settings ---

    fun setHwDecodingMode(mode: HwDecodingMode) = viewModelScope.launch { settingsRepo.setHwDecodingMode(mode) }
    fun setNetworkCacheMs(ms: Int) = viewModelScope.launch { settingsRepo.setNetworkCacheMs(ms) }
    fun setIptvBufferMs(ms: Int) = viewModelScope.launch { settingsRepo.setIptvBufferMs(ms) }
    fun setAutoLowerBitrate(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAutoLowerBitrate(enabled) }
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
    fun setIptvChannelGridView(isGrid: Boolean) = viewModelScope.launch {
        latestSettings = latestSettings.copy(iptvChannelGridView = isGrid)
        settingsRepo.setIptvChannelGridView(isGrid)
    }
    fun setCustomStartScreenEnabled(enabled: Boolean) = viewModelScope.launch {
        latestSettings = latestSettings.copy(customStartScreenEnabled = enabled)
        settingsRepo.setCustomStartScreenEnabled(enabled)
    }
    fun setCustomStartScreen(sectionName: String) = viewModelScope.launch {
        latestSettings = latestSettings.copy(customStartScreen = sectionName)
        settingsRepo.setCustomStartScreen(sectionName)
    }
    fun setNavRailHidden(hidden: Boolean) = viewModelScope.launch {
        latestSettings = latestSettings.copy(navRailHidden = hidden)
        settingsRepo.setNavRailHidden(hidden)
    }
    fun setPasswordProtectEnabled(enabled: Boolean) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        latestSettings = latestSettings.copy(passwordProtectEnabled = enabled, passwordUpdatedAtMs = now)
        settingsRepo.setPasswordProtectEnabled(enabled)
        if (!enabled) _isAppUnlocked.value = true
        showToast(if (enabled) str(R.string.password_protection_enabled) else str(R.string.password_protection_disabled))
        scheduleBackgroundSync()
    }
    fun setAppPassword(password: String) = viewModelScope.launch {
        val clean = if (password.isBlank()) "" else password
        val autoEnable = clean.isNotBlank()
        val now = System.currentTimeMillis()
        latestSettings = latestSettings.copy(
            appPassword = clean,
            passwordProtectEnabled = autoEnable,
            passwordUpdatedAtMs = now
        )
        settingsRepo.setAppPassword(clean)
        settingsRepo.setPasswordProtectEnabled(autoEnable)
        if (!autoEnable) _isAppUnlocked.value = true
        showToast(if (autoEnable) str(R.string.password_saved_enabled) else str(R.string.password_cleared_disabled))
        scheduleBackgroundSync()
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
        showToast(str(R.string.video_enhancements_reset))
    }

    fun clearDirectoryCache() {
        networkRepo.clearCache()
        showToast(str(R.string.dir_cache_cleared))
    }

    fun clearWatchHistory() {
        viewModelScope.launch {
            syncManager.recordWatchHistoryDeleted(db.watchHistoryDao().getAllUris())
            db.watchHistoryDao().clearAll()
            scheduleBackgroundSync()
            showToast(str(R.string.watch_history_cleared))
        }
    }

    fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    fun clearToast() {
        _toastMessage.value = null
    }
}
