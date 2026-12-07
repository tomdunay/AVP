package com.avp.tv.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.avp.tv.AvpApplication
import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.model.DiscoveredDevice
import com.avp.tv.data.model.NetworkServer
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

class MainViewModel(application: Application) : AndroidViewModel(application) {

    internal val app = application as AvpApplication
    internal val db = app.database
    internal val settingsRepo = app.settingsRepository
    internal val networkRepo = app.networkRepository
    internal val lanDiscovery = app.lanDiscoveryManager
    internal val iptvRepo = app.iptvRepository
    internal val syncManager = app.multiTvSyncManager

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        AppSettings()
    )

    @Volatile
    internal var latestSettings: AppSettings = AppSettings()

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

    internal val _selectedSection = MutableStateFlow(NavSection.NETWORK)
    val selectedSection: StateFlow<NavSection> = _selectedSection.asStateFlow()

    internal val _browserState = MutableStateFlow(BrowserUiState())
    val browserState: StateFlow<BrowserUiState> = _browserState.asStateFlow()

    internal val _iptvState = MutableStateFlow(IptvUiState())
    val iptvState: StateFlow<IptvUiState> = _iptvState.asStateFlow()

    internal val _playbackSession = MutableStateFlow<PlaybackSession?>(null)
    val playbackSession: StateFlow<PlaybackSession?> = _playbackSession.asStateFlow()

    internal val _settingsLoaded = MutableStateFlow(false)
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded.asStateFlow()

    internal val _isAppUnlocked = MutableStateFlow(false)
    val isAppUnlocked: StateFlow<Boolean> = _isAppUnlocked.asStateFlow()

    internal val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    internal val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    internal val _syncStatusText = MutableStateFlow<String?>(null)
    val syncStatusText: StateFlow<String?> = _syncStatusText.asStateFlow()

    internal val scrollMemory = HashMap<String, Int>()
    internal val deadChannelTimestamps = HashMap<String, Long>()
    internal var loadJob: Job? = null
    internal var autoSyncJob: Job? = null
    internal var streamCheckJob: Job? = null
    internal var hasRunStartupSync = false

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
            settingsRepo.settingsFlow.collect { s ->
                latestSettings = s
                if (!_settingsLoaded.value) {
                    _settingsLoaded.value = true
                    if (!s.passwordProtectEnabled || s.appPassword.isBlank()) {
                        _isAppUnlocked.value = true
                    }
                    if (s.syncEnabled && !hasRunStartupSync) {
                        hasRunStartupSync = true
                        syncNow(silent = true)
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

    fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    fun clearToast() {
        _toastMessage.value = null
    }
}
