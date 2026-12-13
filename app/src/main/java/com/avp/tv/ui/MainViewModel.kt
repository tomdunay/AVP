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
            result.onSuccess { groups ->
                _iptvState.update {
                    it.copy(
                        countries = groups,
                        isLoading = false,
                        isBackgroundUpdating = false,
                        lastUpdatedMs = if (source == IptvSource.COUNTRIES) iptvRepo.lastUpdatedMs else it.lastUpdatedMs,
                        errorMessage = null
                    )
                }
                if (source == IptvSource.COUNTRIES && !forceRefresh && iptvRepo.isCacheStale()) {
                    autoRefreshIptvInBackground()
                }
            }.onFailure { err ->
                _iptvState.update {
                    it.copy(isLoading = false, isBackgroundUpdating = false, errorMessage = err.message ?: str(R.string.err_load_iptv))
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

    private fun toggleSyncedSet(
        set: SyncedSet,
        key: String,
        onMsg: String,
        offMsg: String,
        toggle: suspend () -> Boolean
    ) {
        viewModelScope.launch {
            val active = toggle()
            syncManager.recordSetChange(set, listOf(key), present = active)
            showToast(if (active) onMsg else offMsg)
            scheduleBackgroundSync()
        }
    }

    private fun toggleFavorite(
        entity: FavoriteEntity,
        addedToast: String,
        removedToast: (FavoriteEntity) -> String = { str(R.string.removed_from_favorites, it.alias) }
    ) {
        viewModelScope.launch {
            val existing = db.favoriteDao().getByUri(entity.fullUri)
            if (existing != null) {
                db.favoriteDao().deleteById(existing.id)
                syncManager.recordFavoriteDeleted(existing.fullUri)
                showToast(removedToast(existing))
            } else {
                db.favoriteDao().insert(entity)
                syncManager.recordFavoriteAdded(entity.fullUri)
                showToast(addedToast)
            }
            scheduleBackgroundSync()
        }
    }

    fun toggleHideIptvChannel(channel: IptvChannel) = toggleSyncedSet(
        set = SyncedSet.HIDDEN_CHANNELS,
        key = channel.streamUrl,
        onMsg = str(R.string.hidden_name, channel.name),
        offMsg = str(R.string.unhidden_name, channel.name)
    ) { settingsRepo.toggleHiddenIptvChannel(channel.streamUrl) }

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

    fun toggleFavoriteIptvCountry(country: String) = toggleFavorite(
        entity = FavoriteEntity(
            alias = "$country (IPTV)",
            serverId = 0L,
            path = country,
            fullUri = "iptv-country://$country",
            protocol = "IPTV_COUNTRY",
            isDirectory = true
        ),
        addedToast = str(R.string.added_to_favorites, country),
        removedToast = { str(R.string.removed_from_favorites, country) }
    )

    fun togglePinIptvCountryToTop(country: String) = toggleSyncedSet(
        set = SyncedSet.PINNED_COUNTRIES,
        key = country,
        onMsg = str(R.string.pinned_to_top_name, country),
        offMsg = str(R.string.unpinned_from_top_name, country)
    ) { settingsRepo.togglePinnedIptvCountry(country) }

    fun togglePinIptvChannelToTop(channel: IptvChannel) = toggleSyncedSet(
        set = SyncedSet.PINNED_CHANNELS,
        key = channel.streamUrl,
        onMsg = str(R.string.pinned_to_top_name, channel.name),
        offMsg = str(R.string.unpinned_from_top_name, channel.name)
    ) { settingsRepo.togglePinnedIptvChannel(channel.streamUrl) }

    fun toggleFavoriteIptvChannel(channel: IptvChannel) = toggleFavorite(
        entity = FavoriteEntity(
            alias = channel.name,
            serverId = 0L,
            path = channel.country,
            fullUri = channel.streamUrl,
            protocol = NetworkProtocol.HTTP.name,
            isDirectory = false
        ),
        addedToast = str(R.string.pinned_to_favorites_name, channel.name),
        removedToast = { str(R.string.removed_from_favorites, channel.name) }
    )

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

    private fun openIptvGroup(groupKey: String) {
        stopLanDiscovery()
        closeBrowser()
        _selectedSection.value = NavSection.IPTV
        val src = IptvSource.forGroupKey(groupKey)
        if (_iptvState.value.source != src) {
            selectIptvSource(src)
        } else if (_iptvState.value.countries.isEmpty() && !_iptvState.value.isLoading) {
            loadIptv(forceRefresh = false)
        }
        selectIptvCountry(groupKey)
    }

    fun openFavorite(favorite: FavoriteEntity) {
        viewModelScope.launch {
            // Handle pinned IPTV country favorites
            if (favorite.protocol == "IPTV_COUNTRY" || favorite.fullUri.startsWith("iptv-country://")) {
                openIptvGroup(favorite.path.ifBlank { favorite.fullUri.removePrefix("iptv-country://") })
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
        applyBrowserStack(_browserState.value.navStack + newEntry)
    }

    private fun applyBrowserStack(stack: List<BrowserStackEntry>) {
        val top = stack.last()
        _browserState.update {
            it.copy(
                currentPath = top.path,
                currentDirectUri = top.directUri,
                navStack = stack,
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
        applyBrowserStack(state.navStack.dropLast(1))
        return true
    }

    fun navigateToBreadcrumb(index: Int) {
        val state = _browserState.value
        if (state.server == null || index < 0 || index >= state.navStack.size || index == state.navStack.lastIndex) return
        applyBrowserStack(state.navStack.take(index + 1))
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
            fun updateIfSameDir(transform: (BrowserUiState) -> BrowserUiState) {
                _browserState.update { cur ->
                    if (cur.server?.id == server.id && cur.currentPath == path && cur.currentDirectUri == directUri) {
                        transform(cur)
                    } else cur
                }
            }

            val cachedEntry = networkRepo.getCachedEntry(server, path, directUri)
            val cacheAgeMs = cachedEntry?.let { System.currentTimeMillis() - it.timestampMs } ?: Long.MAX_VALUE
            val isFreshCache = cachedEntry != null && cachedEntry.items.isNotEmpty() && cacheAgeMs < 5 * 60_000L

            if (isFreshCache && !forceRefresh) {
                val sorted = withContext(Dispatchers.Default) {
                    networkRepo.sortAndFilter(cachedEntry!!.items, _browserState.value.sortOrder, showHidden, _browserState.value.searchQuery)
                }
                updateIfSameDir {
                    it.copy(rawItems = cachedEntry!!.items, visibleItems = sorted, isLoading = false, isRefreshing = false, errorMessage = null, initialScrollIndex = savedIndex)
                }
                return@launch
            }

            val needsFullLoad = cachedEntry == null || cachedEntry.items.isEmpty()
            val staleSorted = if (!needsFullLoad) {
                withContext(Dispatchers.Default) {
                    networkRepo.sortAndFilter(cachedEntry!!.items, _browserState.value.sortOrder, showHidden, _browserState.value.searchQuery)
                }
            } else emptyList()
            updateIfSameDir {
                it.copy(
                    rawItems = if (needsFullLoad) emptyList() else cachedEntry!!.items,
                    visibleItems = staleSorted,
                    isLoading = needsFullLoad,
                    isRefreshing = !needsFullLoad,
                    errorMessage = null,
                    initialScrollIndex = savedIndex
                )
            }

            val result = networkRepo.listDirectory(server, path, directUri = directUri, forceRefresh = true)
            result.onSuccess { items ->
                val sorted = withContext(Dispatchers.Default) {
                    networkRepo.sortAndFilter(items, _browserState.value.sortOrder, settings.value.showHiddenFiles, _browserState.value.searchQuery)
                }
                updateIfSameDir {
                    it.copy(rawItems = items, visibleItems = sorted, isLoading = false, isRefreshing = false, errorMessage = null, initialScrollIndex = savedIndex)
                }
            }.onFailure { err ->
                updateIfSameDir {
                    it.copy(isLoading = false, isRefreshing = false, errorMessage = err.message ?: str(R.string.err_open_location))
                }
            }
        }
    }

    private fun refilterCurrentDirectory(sortOrder: SortOrder, query: String) {
        val snapshot = _browserState.value
        _browserState.update { it.copy(sortOrder = sortOrder, searchQuery = query) }
        filterJob?.cancel()
        val expectedServerId = snapshot.server?.id
        val expectedPath = snapshot.currentPath
        val expectedDirectUri = snapshot.currentDirectUri
        val items = snapshot.rawItems
        val showHidden = settings.value.showHiddenFiles
        filterJob = viewModelScope.launch {
            val sorted = withContext(Dispatchers.Default) {
                networkRepo.sortAndFilter(items, sortOrder, showHidden, query)
            }
            _browserState.update { cur ->
                if (cur.server?.id == expectedServerId &&
                    cur.currentPath == expectedPath &&
                    cur.currentDirectUri == expectedDirectUri &&
                    cur.rawItems === items &&
                    cur.searchQuery == query &&
                    cur.sortOrder == sortOrder
                ) cur.copy(visibleItems = sorted) else cur
            }
        }
    }

    fun cycleSortOrder() {
        val snapshot = _browserState.value
        val next = SortOrder.entries[(snapshot.sortOrder.ordinal + 1) % SortOrder.entries.size]
        refilterCurrentDirectory(sortOrder = next, query = snapshot.searchQuery)
    }

    fun toggleViewMode() {
        val next = if (_browserState.value.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
        _browserState.update { it.copy(viewMode = next) }
    }

    fun updateSearchQuery(query: String) {
        refilterCurrentDirectory(sortOrder = _browserState.value.sortOrder, query = query)
    }

    // --- Favorites ---

    fun toggleFavoriteItem(item: NetworkFileItem) = toggleFavorite(
        entity = FavoriteEntity(
            alias = item.name,
            serverId = item.serverId,
            path = item.path,
            fullUri = item.fullUri,
            protocol = item.protocol.name,
            isDirectory = item.isDirectory
        ),
        addedToast = str(R.string.pinned_to_favorites_name, item.name)
    )

    fun togglePinCurrentFolder() {
        val state = _browserState.value
        val server = state.server ?: return
        val defaultAlias = state.breadcrumbs.lastOrNull() ?: server.name
        toggleFavorite(
            entity = FavoriteEntity(
                alias = defaultAlias,
                serverId = server.id,
                path = state.currentPath,
                fullUri = state.currentFolderUri,
                protocol = server.protocol.name,
                isDirectory = true
            ),
            addedToast = str(R.string.pinned_to_favorites_name, defaultAlias)
        )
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
        val visibleIdx = state.visibleItems.indexOfFirst { it.fullUri == item.fullUri }
        if (visibleIdx >= 0) {
            rememberScrollIndex(visibleIdx)
            _browserState.update { it.copy(initialScrollIndex = visibleIdx) }
        }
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

    private suspend fun loadSavedServer(serverId: Long): NetworkServer? =
        if (serverId > 0L) db.serverDao().getById(serverId)?.toModel() else null

    fun playFromHistory(entry: WatchHistoryEntity) {
        stopLanDiscovery()
        viewModelScope.launch {
            val server = loadSavedServer(entry.serverId)
            val isLiveIptv = server == null && FileFormatUtils.isStreamUri(entry.uri)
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
            val parentUri = if (!isLiveIptv) entry.uri.substringBeforeLast('/', "").ifBlank { null } else null
            val initialSession = PlaybackSession(
                currentItem = item,
                playlist = listOf(item),
                currentIndex = 0,
                sidecarSubtitles = emptyList(),
                startPositionMs = startPos,
                server = server,
                parentPath = entry.parentPath,
                parentDirectUri = parentUri,
                isIptv = isLiveIptv
            )
            lastPlaybackSession = initialSession
            _playbackSession.value = initialSession

            // Hydrate the sibling folder playlist in the background so Up Next, Auto-Play Next,
            // and Previous/Next episode controls work seamlessly when resuming from Continue Watching.
            if (!isLiveIptv && server != null) {
                val dirResult = networkRepo.listDirectory(
                    server = server,
                    relativePath = entry.parentPath,
                    directUri = parentUri,
                    forceRefresh = false
                )
                dirResult.onSuccess { rawItems ->
                    val sorted = withContext(Dispatchers.Default) {
                        networkRepo.sortAndFilter(
                            rawItems,
                            _browserState.value.sortOrder,
                            settings.value.showHiddenFiles,
                            ""
                        )
                    }
                    val videoPlaylist = sorted.filter { it.isVideo }
                    val foundIdx = videoPlaylist.indexOfFirst { it.fullUri == entry.uri }
                        .takeIf { it >= 0 }
                        ?: videoPlaylist.indexOfFirst { it.name.equals(entry.title, ignoreCase = true) }
                    if (foundIdx >= 0 && videoPlaylist.size > 1) {
                        _playbackSession.update { cur ->
                            if (cur != null && cur.currentItem.fullUri == entry.uri && cur.playlist.size <= 1) {
                                cur.copy(
                                    playlist = videoPlaylist,
                                    currentIndex = foundIdx
                                ).also { lastPlaybackSession = it }
                            } else {
                                cur
                            }
                        }
                    }
                }
            }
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
            val isLiveIptv = FileFormatUtils.isStreamUri(item.fullUri)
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

    private fun transientServerFromUri(uri: String, defaultHost: String = ""): NetworkServer {
        val parsed = android.net.Uri.parse(uri)
        val host = parsed.host ?: defaultHost
        val proto = inferProtocolFromUri(uri)
        return NetworkServer(
            id = 0L,
            name = host,
            protocol = proto,
            host = host,
            port = if (parsed.port > 0) parsed.port else proto.defaultPort
        )
    }

    private fun stepPlaylist(delta: Int): Boolean {
        val session = _playbackSession.value ?: return false
        val targetIdx = session.currentIndex + delta
        if (targetIdx !in session.playlist.indices) return false
        val targetItem = session.playlist[targetIdx]
        if (session.server == null && _selectedSection.value == NavSection.IPTV &&
            session.parentPath.isNotBlank() && _iptvState.value.selectedCountry == session.parentPath
        ) {
            rememberIptvChannelIndex(session.parentPath, targetIdx)
        }
        val subtitles = session.server?.let {
            networkRepo.findSidecarSubtitles(it, session.parentPath, targetItem.name, session.parentDirectUri)
        } ?: emptyList()
        val updated = session.copy(
            currentItem = targetItem,
            currentIndex = targetIdx,
            sidecarSubtitles = subtitles,
            startPositionMs = 0L,
            previousChannelItem = session.currentItem
        )
        lastPlaybackSession = updated
        _playbackSession.value = updated
        return true
    }

    fun playNextInPlaylist(): Boolean = stepPlaylist(+1)

    fun playPreviousInPlaylist(): Boolean = stepPlaylist(-1)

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
            if (entry.serverId <= 0L && FileFormatUtils.isStreamUri(entry.uri)) {
                if (entry.parentPath.isNotBlank()) openIptvGroup(entry.parentPath)
                return@launch
            }
            val parentUri = entry.uri.substringBeforeLast('/', "").ifBlank { null }
            val server = loadSavedServer(entry.serverId)
                ?: transientServerFromUri(entry.uri, defaultHost = "Network")
            openServer(server, entry.parentPath, initialDirectUri = parentUri)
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

    private suspend fun deleteItemAndCleanup(
        server: NetworkServer,
        item: NetworkFileItem,
        onDeleted: () -> Unit = {}
    ) {
        showToast(str(R.string.deleting_name, item.name))
        networkRepo.deleteItem(server, item).onSuccess {
            db.favoriteDao().deleteByUri(item.fullUri)
            db.watchHistoryDao().deleteByUri(item.fullUri)
            syncManager.recordFavoriteDeleted(item.fullUri)
            syncManager.recordWatchHistoryDeleted(item.fullUri)
            onDeleted()
            if (_browserState.value.server != null) refreshCurrentDirectory()
            scheduleBackgroundSync()
            showToast(str(R.string.deleted_name, item.name))
        }.onFailure { err ->
            showToast(str(R.string.delete_failed, err.message ?: str(R.string.delete_failed_default)))
        }
    }

    fun deleteFromHistory(entry: WatchHistoryEntity) {
        viewModelScope.launch {
            val parsed = android.net.Uri.parse(entry.uri)
            val server = loadSavedServer(entry.serverId) ?: transientServerFromUri(entry.uri)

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
            deleteItemAndCleanup(server, item)
        }
    }

    fun deleteNetworkItem(item: NetworkFileItem) {
        val server = _browserState.value.server ?: return
        viewModelScope.launch {
            deleteItemAndCleanup(server, item) {
                _browserState.update { state ->
                    state.copy(
                        rawItems = state.rawItems.filterNot { it.id == item.id || it.fullUri == item.fullUri },
                        visibleItems = state.visibleItems.filterNot { it.id == item.id || it.fullUri == item.fullUri }
                    )
                }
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
        val wasPip = _isPipMode.value
        val closingSession = _playbackSession.value
        _isPipMode.value = false
        closingSession?.let { lastPlaybackSession = it }
        _playbackSession.value = null

        // When exiting a fullscreen network video (e.g. episode ended or Back pressed),
        // reopen the exact folder the video was in instead of dropping back to the top of the Network tab.
        if (!wasPip && closingSession != null && !closingSession.isIptv) {
            val browser = _browserState.value
            val sameFolderOpen = browser.server != null &&
                closingSession.server != null &&
                browser.server.id == closingSession.server.id &&
                browser.currentPath == closingSession.parentPath
            if (sameFolderOpen) {
                val itemIdx = browser.visibleItems.indexOfFirst { it.fullUri == closingSession.currentItem.fullUri }
                if (itemIdx >= 0) {
                    rememberScrollIndex(itemIdx)
                    _browserState.update { it.copy(initialScrollIndex = itemIdx) }
                }
            } else {
                val targetServer = closingSession.server
                    ?: if (!FileFormatUtils.isStreamUri(closingSession.currentItem.fullUri)) {
                        transientServerFromUri(closingSession.currentItem.fullUri).takeIf { it.host.isNotBlank() }
                    } else null
                if (targetServer != null) {
                    val parentUri = closingSession.parentDirectUri
                        ?: closingSession.currentItem.fullUri.substringBeforeLast('/', "").ifBlank { null }
                    openServer(targetServer, closingSession.parentPath, initialDirectUri = parentUri)
                }
            }
        }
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

    private suspend fun applySyncTarget(
        serverId: Long,
        folderPath: String,
        toastMessage: (cleanPath: String) -> String
    ) {
        val clean = folderPath.trim().trim('/', '\\')
        latestSettings = latestSettings.copy(syncServerId = serverId, syncFolderPath = clean)
        settingsRepo.setSyncTarget(serverId, clean)
        showToast(toastMessage(clean))
        if (latestSettings.syncEnabled) syncNow(silent = false)
    }

    fun setSyncTarget(serverId: Long, folderPath: String) {
        viewModelScope.launch {
            applySyncTarget(serverId, folderPath) { str(R.string.sync_folder_updated) }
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
            applySyncTarget(resolvedServerId, folderPath) { clean ->
                str(R.string.sync_folder_set_to, server.name, clean.ifBlank { server.shareName })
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
    fun setIptvChannelGridView(isGrid: Boolean) = viewModelScope.launch { settingsRepo.setIptvChannelGridView(isGrid) }
    fun setCustomStartScreenEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepo.setCustomStartScreenEnabled(enabled) }
    fun setCustomStartScreen(sectionName: String) = viewModelScope.launch { settingsRepo.setCustomStartScreen(sectionName) }
    fun setNavRailHidden(hidden: Boolean) = viewModelScope.launch { settingsRepo.setNavRailHidden(hidden) }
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
