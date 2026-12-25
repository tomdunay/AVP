package com.avp.tv.ui

import androidx.core.content.edit
import kotlinx.coroutines.withTimeoutOrNull
import com.avp.tv.data.iptv.ChannelLogos
import com.avp.tv.data.iptv.ChannelWatch
import com.avp.tv.ui.modern.topTab
import com.avp.tv.ui.modern.startTab
import com.avp.tv.ui.modern.TopTab
import kotlinx.coroutines.CancellationException
import java.io.File
import com.avp.tv.data.network.LibraryIndex
import com.avp.tv.data.network.IndexedFile
import com.avp.tv.data.db.isChannel
import android.app.Application
import androidx.core.net.toUri
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.avp.tv.AvpApplication
import com.avp.tv.ExternalActivityGuard
import com.avp.tv.R
import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.data.db.ServerEntity
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.data.iptv.IptvSource
import com.avp.tv.data.model.DiscoveredDevice
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.model.ResumeMode
import com.avp.tv.data.model.SortOrder
import com.avp.tv.data.model.ViewMode
import com.avp.tv.data.network.NetBiosResolver
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.data.prefs.PasswordHasher
import com.avp.tv.data.prefs.PrefWriter
import com.avp.tv.i18n.str
import com.avp.tv.player.isLiveChannel
import com.avp.tv.player.isMistimedChannel
import com.avp.tv.player.isVideoFileUrl
import com.avp.tv.ui.browser.Episodes
import com.avp.tv.ui.browser.VideoFrames
import com.avp.tv.ui.iptv.ChannelDirectory
import com.avp.tv.ui.iptv.ChannelHealth
import com.avp.tv.ui.iptv.SearchCheck
import com.avp.tv.ui.iptv.ChannelLists
import com.avp.tv.ui.iptv.ChannelListStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.UUID

private const val OPENING_LAST = "opening_last_channel"
private const val OPENING_LAST_MS = 10_000L

class MainViewModel(application: Application) : AndroidViewModel(application), PrefWriter {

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
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favorites: StateFlow<List<FavoriteEntity>> = db.favoriteDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val watchHistory: StateFlow<List<WatchHistoryEntity>> = db.watchHistoryDao().observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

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

    @OptIn(ExperimentalCoroutinesApi::class)
    val watchHistoryMap = _browserState
        .map { it.rawItems }
        .distinctUntilChanged()
        .map { items -> items.filter { !it.isDirectory }.map { it.fullUri } }
        .flatMapLatest { uris ->
            if (uris.isEmpty()) flowOf(emptyMap<String, WatchHistoryEntity>())
            else combine(uris.chunked(900).map { db.watchHistoryDao().observeFiles(it) }) { chunks ->
                chunks.asSequence().flatten().associateBy { it.uri }
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val modern get() = latestSettings.modernLayout

    private val _searchOpen = MutableStateFlow(false)
    val searchOpen: StateFlow<Boolean> = _searchOpen.asStateFlow()

    /** The Help page of the new layout, over whatever page was open. */
    private val _helpOpen = MutableStateFlow(false)
    val helpOpen: StateFlow<Boolean> = _helpOpen.asStateFlow()
    val searchQuery = MutableStateFlow("")

    private val _liveTab = MutableStateFlow(LiveTab.MINE)
    val liveTab: StateFlow<LiveTab> = _liveTab.asStateFlow()

    /** Where a channel group was opened from, so Back can return there. */
    private data class Origin(val section: NavSection, val searching: Boolean, val tab: LiveTab)
    private var groupOrigin: Origin? = null

    /** The folder Back leaves from: folders above it were never opened by the user. */
    private var browserFloor = 1

    /** The last highlighted item on each page of the new layout. */
    val focusMemory = HashMap<String, String>()

    val home: StateFlow<HomeData?> = combine(
        db.watchHistoryDao().observeUnfinished(), db.watchHistoryDao().observeRecent(),
        db.watchHistoryDao().observeStreams(), db.favoriteDao().observeAll(), db.serverDao().observeAll()
    ) { unfinished, recent, streams, saved, locations ->
        val (channels, places) = saved.partition { it.isChannel }
        HomeData(
            unfinished = unfinished,
            // Marking a video as watched by hand stores it without a time.
            watched = recent.filter { it.durationMs > 0L && it.lastPlayedMs > 0L },
            channels = channels,
            recentChannels = streams.filter { FileFormatUtils.isStreamUri(it.uri) },
            places = places,
            servers = locations.map { it.toModel() }
        )
    }.combine(settingsRepo.settingsFlow.map { it.hiddenSections }.distinctUntilChanged()) { data, hidden ->
        data.without(hideLibrary = !TopTab.LIBRARY.isShown(hidden), hideLive = !TopTab.LIVE.isShown(hidden))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val libraryIndex = LibraryIndex(File(app.noBackupFilesDir, "library_index"), networkRepo::scanDirectory)
    private val _indexState = MutableStateFlow(IndexState())
    val indexState: StateFlow<IndexState> = _indexState.asStateFlow()
    private var indexJob: Job? = null

    private val _iptvState = MutableStateFlow(IptvUiState())
    val iptvState: StateFlow<IptvUiState> = _iptvState.asStateFlow()

    private val _playbackSession = MutableStateFlow<PlaybackSession?>(null)
    private val listStore = ChannelListStore(app)
    internal val channelLists = listStore.data.catch { error ->
        if (error !is java.io.IOException && error !is org.json.JSONException) throw error
        showToast(str(R.string.channel_list_load_error))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ChannelLists())
    val playbackSession = combine(_playbackSession, channelLists) { session, lists ->
        session?.let(lists::forPlayback)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    internal fun updateChannelLists(change: (ChannelLists) -> ChannelLists) {
        viewModelScope.launch {
            try {
                listStore.update(change)
            } catch (error: Exception) {
                if (error !is java.io.IOException && error !is org.json.JSONException) throw error
                showToast(str(R.string.channel_list_save_error))
            }
        }
    }

    internal val listPicker = MutableStateFlow<NetworkFileItem?>(null)

    fun chooseChannelList(channel: IptvChannel) {
        listPicker.value = NetworkFileItem.video(channel.streamUrl, channel.name, channel.country, NetworkProtocol.HTTP,
            channelLogoUrl = channel.logoUrl)
    }

    fun choosePlayingChannelList() {
        playingChannel()?.let(::chooseChannelList)
    }

    private val _isPipMode = MutableStateFlow(false)
    val isPipMode: StateFlow<Boolean> = _isPipMode.asStateFlow()

    private val _settingsLoaded = MutableStateFlow(false)
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded.asStateFlow()

    private val _isAppUnlocked = MutableStateFlow(false)
    val isAppUnlocked: StateFlow<Boolean> = _isAppUnlocked.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    /** The video waiting for the "continue or start over" question, answered by [resolveResume]. */
    private val _resumeRequest = MutableStateFlow<PlaybackSession?>(null)
    val resumeRequest: StateFlow<PlaybackSession?> = _resumeRequest.asStateFlow()
    private var decision: CompletableDeferred<Boolean?>? = null

    private data class FolderFocus(val index: Int, val uri: String?)
    private val scrollMemory = object : LinkedHashMap<String, FolderFocus>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FolderFocus>?): Boolean = size > 256
    }
    val channelDirectory = ChannelDirectory(app)
    val channelLogos = ChannelLogos(app) { loadGroups(it) }

    suspend fun learnLogos(data: HomeData) = channelLogos.learn(
        data.channels.associate { it.fullUri to it.path } + data.recentChannels.associate { it.uri to it.parentPath })

    private val health = ChannelHealth(viewModelScope, iptvRepo, _iptvState, channelDirectory, ::showToast)
    private var loadJob: Job? = null
    private var filterJob: Job? = null
    private var iptvLoadJob: Job? = null
    private var iptvBgRefreshJob: Job? = null
    private var lastPlaybackSession: PlaybackSession? = null

    init {
        viewModelScope.launch(Dispatchers.Default) {
            val history = db.watchHistoryDao()
            history.getAll().filter(::isMistimedChannel).forEach { history.markLive(it.uri) }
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
                    if (s.startOnLastChannel) startOnLastChannel()
                    if (s.modernLayout) openTab(startTab(s.hiddenSections)) else {
                    val preferred = if (s.customStartScreenEnabled) s.customStartScreen else NavSection.NETWORK.name
                    val target = NavSection.entries.firstOrNull { it.name == preferred } ?: NavSection.NETWORK
                    selectSection(target.visibleOrFallback(s.hiddenSections))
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
                        if (state.rawItems === curBrowser.rawItems && state.searchQuery == curBrowser.searchQuery &&
                            state.sortOrder == curBrowser.sortOrder) {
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

    /** Like a television: straight to the channel that was on last. Back leads to the usual first page. */
    private fun startOnLastChannel() {
        val prefs = app.getSharedPreferences("startup", android.content.Context.MODE_PRIVATE)
        // A channel that took the app down must not do so on every start.
        if (prefs.getBoolean(OPENING_LAST, false)) return prefs.edit { remove(OPENING_LAST) }
        viewModelScope.launch {
            _isAppUnlocked.first { it }
            val last = home.first { it != null }?.recentChannels?.firstOrNull { !isVideoFileUrl(it.uri) } ?: return@launch
            if (_playbackSession.value != null) return@launch
            prefs.edit(commit = true) { putBoolean(OPENING_LAST, true) }
            playRecentChannel(last)
            withTimeoutOrNull(OPENING_LAST_MS) { _playbackSession.first { it == null } }
            prefs.edit { remove(OPENING_LAST) }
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

    // --- New layout ---

    /** Opens Live TV on the user's own channels, or on the country list while there are none. */
    fun openLiveTv() {
        _liveTab.value = if (home.value?.channels.isNullOrEmpty()) LiveTab.BROWSE else LiveTab.MINE
        if (_iptvState.value.selectedCountry != null) selectIptvCountry(null)
        selectSection(NavSection.IPTV)
    }

    fun selectLiveTab(tab: LiveTab) {
        groupOrigin = null
        _liveTab.value = tab
    }

    fun selectLiveSource(source: IptvSource) {
        selectLiveTab(LiveTab.BROWSE)
        selectIptvSource(source)
    }

    fun openSearch() {
        _helpOpen.value = false
        if (_browserState.value.server != null) closeBrowser()
        stopLanDiscovery()
        _searchOpen.value = true
        refreshIndex(force = false)
    }

    private fun closeSearch() {
        _searchOpen.value = false
        searchQuery.value = ""
        focusMemory.remove("search")
        // Thousands of names: only keep them in memory while search is showing.
        if (indexJob?.isActive != true) _indexState.value = IndexState()
    }

    internal fun openTab(tab: TopTab) {
        when (tab) {
            TopTab.HOME -> selectSection(NavSection.HOME)
            TopTab.LIVE -> if (home.value != null) openLiveTv() else viewModelScope.launch {
                home.first { it != null }
                openLiveTv()
            }
            TopTab.LIBRARY -> selectSection(NavSection.NETWORK)
            TopTab.SEARCH -> openSearch()
            TopTab.SETTINGS -> selectSection(NavSection.SETTINGS)
            TopTab.HELP -> _helpOpen.value = true
        }
    }

    /** One step back in the new layout. False on the first tab, where Back leaves the app. */
    fun goBack(): Boolean {
        if (_helpOpen.value) {
            _helpOpen.value = false
            return true
        }
        if (_browserState.value.server != null) return navigateUp()
        val start = startTab(latestSettings.hiddenSections)
        if (_searchOpen.value) {
            if (start == TopTab.SEARCH) return false
            closeSearch()
            return true
        }
        if (_selectedSection.value == NavSection.IPTV && _liveTab.value == LiveTab.BROWSE) {
            if (_iptvState.value.selectedCountry != null) {
                val origin = groupOrigin
                selectIptvCountry(null)
                if (origin != null) {
                    selectSection(origin.section)
                    _liveTab.value = origin.tab
                    _searchOpen.value = origin.searching
                }
                return true
            }
            if (!home.value?.channels.isNullOrEmpty()) {
                selectLiveTab(LiveTab.MINE)
                return true
            }
        }
        if (topTab(_selectedSection.value, browsing = false, searching = false) == start) return false
        openTab(start)
        return true
    }

    /** Reads the saved index, then walks servers whose index is over a day old, or all of them with [force]. */
    fun refreshIndex(force: Boolean) {
        if (indexJob?.isActive == true || !TopTab.LIBRARY.isShown(latestSettings.hiddenSections)) return
        indexJob = viewModelScope.launch {
            val locations = db.serverDao().observeAll().first().map { it.toModel() }
            val known = LinkedHashMap<Long, List<IndexedFile>>()
            for (server in locations) known[server.id] = libraryIndex.load(server)
            _indexState.value = IndexState(files = known.values.flatten())
            val unreachable = ArrayList<String>()
            for (server in locations) {
                if (!force && !withContext(Dispatchers.IO) { libraryIndex.isStale(server.id) }) continue
                _indexState.update { it.copy(scanning = server.name, folders = 0) }
                val old = known[server.id].orEmpty()
                try {
                    known[server.id] = libraryIndex.scan(server, beforeFolder = {
                        // Playback and the folder on screen come first.
                        _playbackSession.first { it == null }
                        _browserState.first { !it.isLoading }
                    }) { found, folders ->
                        // Until the walk is complete, the previous names are the better list.
                        if (old.isEmpty()) known[server.id] = found
                        _indexState.update { it.copy(files = known.values.flatten(), folders = folders) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    unreachable += server.name
                }
                _indexState.update { it.copy(files = known.values.flatten()) }
            }
            _indexState.update { it.copy(scanning = null, unreachable = unreachable) }
            if (!_searchOpen.value) _indexState.value = IndexState()
        }
    }

    fun stopIndexing() {
        indexJob?.cancel()
        _indexState.update { it.copy(scanning = null) }
    }

    fun openIndexed(file: IndexedFile) {
        viewModelScope.launch {
            if (file.isDirectory) {
                loadSavedServer(file.serverId)?.let { openServer(it, file.path, initialDirectUri = file.uri) }
            } else playFromHistory(historyFor(file))
        }
    }

    fun openIndexedFolder(file: IndexedFile) {
        viewModelScope.launch { openFolderFromHistory(historyFor(file)) }
    }

    private suspend fun historyFor(file: IndexedFile) = db.watchHistoryDao().getByUri(file.uri)
        ?: WatchHistoryEntity(file.uri, file.name, file.serverId, file.parentPath, positionMs = 0L, durationMs = 0L)

    private fun FavoriteEntity.toChannel() = IptvChannel(fullUri, alias, fullUri, path)
    private fun WatchHistoryEntity.toChannel() = IptvChannel(uri, title, uri, parentPath)

    /** Plays a favorite channel; next and previous move through the other favorites. */
    fun playFavoriteChannel(favorite: FavoriteEntity) {
        val channels = home.value?.channels.orEmpty().map { it.toChannel() }
        playIptvChannel(favorite.toChannel(), channels, channels.indexOfFirst { it.streamUrl == favorite.fullUri })
    }

    fun playRecentChannel(entry: WatchHistoryEntity) {
        val channels = home.value?.recentChannels.orEmpty().map { it.toChannel() }
        playIptvChannel(entry.toChannel(), channels, channels.indexOfFirst { it.streamUrl == entry.uri })
    }

    fun toggleFavoriteChannel(entry: WatchHistoryEntity) = toggleFavoriteIptvChannel(entry.toChannel())
    fun addChannelToList(entry: WatchHistoryEntity) = chooseChannelList(entry.toChannel())
    fun addChannelToList(favorite: FavoriteEntity) = chooseChannelList(favorite.toChannel())

    /** Swaps two favorites, which need not be neighbors: a page may show only some of them. */
    fun swapFavorites(first: Long, second: Long) {
        viewModelScope.launch {
            db.withTransaction {
                val dao = db.favoriteDao()
                val items = dao.getAll().toMutableList()
                val from = items.indexOfFirst { it.id == first }
                val to = items.indexOfFirst { it.id == second }
                if (from < 0 || to < 0) return@withTransaction
                Collections.swap(items, from, to)
                items.forEachIndexed { index, item -> if (index != item.sortOrder) dao.update(item.copy(sortOrder = index)) }
            }
        }
    }

    private fun addedToast(name: String) =
        str(if (modern) R.string.added_to_favorites else R.string.pinned_to_favorites_name, name)

    fun selectSection(section: NavSection) {
        _selectedSection.value = section
        _helpOpen.value = false
        groupOrigin = null
        if (_searchOpen.value) closeSearch()
        // Close browser overlay when switching top-level rail sections
        if (_browserState.value.server != null) {
            closeBrowser()
        }
        if (section != NavSection.NETWORK && isScanningLan.value) {
            // Release Wi-Fi MulticastLock & stop NetBIOS/UPnP broadcasts when leaving Network tab
            stopLanDiscovery()
        }
        if (section == NavSection.IPTV && (!modern || _liveTab.value == LiveTab.BROWSE)) {
            val cur = _iptvState.value
            if (cur.countries.isEmpty() && !cur.isLoading) {
                loadIptv(forceRefresh = false)
            } else if (!cur.isLoading && !cur.isBackgroundUpdating) {
                viewModelScope.launch {
                    val latest = _iptvState.value
                    if (!latest.isLoading && !latest.isBackgroundUpdating && iptvRepo.isCacheStale(latest.source)) {
                        // Silent background auto-update of old lists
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

    private suspend fun loadGroups(source: IptvSource, forceRefresh: Boolean = false, refreshStale: Boolean = false) =
        if (source == IptvSource.COUNTRIES) {
            iptvRepo.loadCountryGroups(latestSettings.customIptvUrls, refreshStale = refreshStale, forceRefresh = forceRefresh)
        } else {
            iptvRepo.loadSourceGroups(source, forceRefresh = forceRefresh, refreshStale = refreshStale)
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
            val result = loadGroups(source, forceRefresh = forceRefresh)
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
                if (!forceRefresh && iptvRepo.isCacheStale(source)) {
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
        val source = _iptvState.value.source
        iptvBgRefreshJob?.cancel()
        iptvBgRefreshJob = viewModelScope.launch {
            _iptvState.update {
                if (it.source == source) it.copy(isBackgroundUpdating = true) else it
            }
            val result = loadGroups(source, refreshStale = true)
            result.onSuccess { groups ->
                _iptvState.update {
                    if (it.source == source) it.copy(isBackgroundUpdating = false) else it
                }
                // New lists restart an open search, so wait until the user has finished with it.
                _iptvState.first { it.source != source || it.searchQuery.isBlank() }
                _iptvState.update {
                    if (it.source != source) return@update it
                    it.copy(countries = groups, lastUpdatedMs = if (source == IptvSource.COUNTRIES) iptvRepo.lastUpdatedMs else it.lastUpdatedMs)
                }
            }.onFailure {
                _iptvState.update {
                    if (it.source == source) it.copy(isBackgroundUpdating = false) else it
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
                // Taken once, on opening, so the list does not move while it is being used.
                channelRanks = if (country != null && latestSettings.smartChannelSort) {
                    ChannelWatch.ranks(latestSettings.channelWatch, System.currentTimeMillis())
                } else emptyMap(),
                savedCountryGridIndex = fromGridIndex ?: it.savedCountryGridIndex
            )
        }
    }

    internal val searchCheck = SearchCheck { iptvRepo.probeStreamAlive(it) }

    fun cancelStreamCheck() = health.cancelStreamCheck()
    fun checkActiveCountryStreams() = health.checkActiveCountryStreams()

    fun hideOfflineChannelsInActiveCountry() {
        val group = _iptvState.value.activeCountryGroup ?: return
        val dead = _iptvState.value.deadChannelUrls
        val toHide = group.channels
            .map { it.streamUrl }
            .filter { it in dead && it !in latestSettings.hiddenIptvChannels }
        if (toHide.isEmpty()) return
        viewModelScope.launch {
            settingsRepo.hideIptvChannels(toHide)
            showToast(str(R.string.hid_offline, toHide.size))
        }
    }

    fun reportDeadIptvChannel(streamUrl: String) = health.reportDeadIptvChannel(streamUrl)

    private fun toggleIptvSetting(
        onMsg: String,
        offMsg: String,
        toggle: suspend () -> Boolean
    ) {
        viewModelScope.launch {
            val active = toggle()
            showToast(if (active) onMsg else offMsg)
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
                showToast(removedToast(existing))
            } else {
                db.favoriteDao().insert(entity)
                showToast(addedToast)
            }
        }
    }

    fun toggleHideIptvChannel(channel: IptvChannel) = toggleIptvSetting(
        onMsg = str(R.string.hidden_name, channel.name),
        offMsg = str(R.string.unhidden_name, channel.name)
    ) { settingsRepo.toggleHiddenIptvChannel(channel.streamUrl) }

    fun toggleShowHiddenIptvChannels() {
        _iptvState.update { it.copy(showHiddenChannels = !it.showHiddenChannels) }
    }

    fun unhideAllIptvChannels() {
        viewModelScope.launch {
            settingsRepo.unhideAllIptvChannels()
            _iptvState.update { it.copy(showHiddenChannels = false) }
            showToast(str(R.string.hidden_restored))
        }
    }

    fun rememberIptvChannelIndex(country: String, index: Int, streamUrl: String) {
        _iptvState.update {
            it.copy(
                savedChannelIndexByCountry = it.savedChannelIndexByCountry + (country to index),
                savedChannelUrlByCountry = it.savedChannelUrlByCountry + (country to streamUrl)
            )
        }
    }

    fun selectIptvCategory(category: String?) {
        val country = _iptvState.value.selectedCountry ?: return
        _iptvState.update {
            it.copy(
                selectedCategoryByCountry = it.selectedCategoryByCountry + (country to category),
                savedChannelIndexByCountry = it.savedChannelIndexByCountry + (country to 0),
                savedChannelUrlByCountry = it.savedChannelUrlByCountry - country
            )
        }
    }

    suspend fun loadSearchSource(source: IptvSource) = loadGroups(source)

    fun updateIptvSearch(query: String) {
        _iptvState.update { it.copy(searchQuery = query) }
    }

    fun playIptvChannel(channel: IptvChannel, siblingChannels: List<IptvChannel>, clickedIndex: Int) {
        channelLogos.remember(mapOf(channel.streamUrl to channel.logoUrl))
        stopLanDiscovery()
        cancelStreamCheck()
        if (_iptvState.value.searchQuery.isBlank() && _iptvState.value.selectedCountry == channel.country) {
            rememberIptvChannelIndex(channel.country, clickedIndex, channel.streamUrl)
        }
        val playlist = siblingChannels.ifEmpty { listOf(channel) }.map { ch ->
            NetworkFileItem.video(ch.streamUrl, ch.name, ch.country, NetworkProtocol.HTTP,
                channelLogoUrl = ch.logoUrl)
        }
        val index = playlist.indexOfFirst { it.fullUri == channel.streamUrl }.coerceAtLeast(0)
        val prev = _playbackSession.value?.takeIf { it.isIptv }?.currentItem
        startSession(PlaybackSession(
            currentItem = playlist[index],
            playlist = playlist,
            currentIndex = index,
            sidecarSubtitles = emptyList(),
            startPositionMs = 0L,
            server = null,
            parentPath = channel.country,
            isIptv = true,
            previousChannelItem = prev?.takeIf { it.fullUri != channel.streamUrl }
        ))
    }

    fun jumpToLastChannel(): Boolean {
        val session = _playbackSession.value ?: return false
        if (session.isIptv && channelLists.value.active != null) {
            val scoped = channelLists.value.forPlayback(session)
            val last = scoped.previousChannelItem ?: return false
            return playInPlaylist(scoped.playlist.indexOfFirst { it.fullUri == last.fullUri })
        }
        val prev = session.previousChannelItem ?: return false
        val prevIdx = session.playlist.indexOfFirst { it.fullUri == prev.fullUri }
        val targetIdx = if (prevIdx >= 0) prevIdx else session.currentIndex
        if (session.isIptv && session.parentPath.isNotBlank() && prevIdx >= 0) {
            rememberIptvChannelIndex(session.parentPath, prevIdx, prev.fullUri)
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

    fun togglePinIptvCountryToTop(country: String) = toggleIptvSetting(
        onMsg = str(R.string.pinned_to_top_name, country),
        offMsg = str(R.string.unpinned_from_top_name, country)
    ) { settingsRepo.togglePinnedIptvCountry(country) }

    fun togglePinIptvChannelToTop(channel: IptvChannel) = toggleIptvSetting(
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
        addedToast = addedToast(channel.name),
        removedToast = { str(R.string.removed_from_favorites, channel.name) }
    )

    private fun playingChannel(): IptvChannel? = _playbackSession.value?.takeIf { it.isIptv }?.currentItem?.let {
        IptvChannel(id = it.fullUri, name = it.name, streamUrl = it.fullUri, country = it.path, logoUrl = it.channelLogoUrl)
    }

    fun toggleFavoritePlayingChannel() { playingChannel()?.let(::toggleFavoriteIptvChannel) }

    fun togglePinPlayingChannel() { playingChannel()?.let(::togglePinIptvChannelToTop) }

    fun addCustomIptvUrl(url: String) {
        val clean = url.trim()
        val parsed = runCatching { clean.toUri() }.getOrNull()
        val validScheme = parsed?.scheme?.lowercase() in setOf("http", "https")
        if (clean.isBlank() || !validScheme || parsed?.host.isNullOrBlank()) {
            showToast(str(R.string.err_download_iptv))
            return
        }
        viewModelScope.launch {
            settingsRepo.addCustomIptvUrl(clean)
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

    private fun rememberScrollIndex(index: Int, uri: String? = null) {
        val st = _browserState.value
        val srv = st.server ?: return
        scrollMemory[networkRepo.cacheKey(srv, st.currentPath, st.currentDirectUri)] =
            FolderFocus(index, uri ?: st.visibleItems.getOrNull(index)?.fullUri)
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

    private fun folderKey(server: NetworkServer, path: String, direct: String?) =
        UUID.nameUUIDFromBytes(networkRepo.cacheKey(server, path, direct).toByteArray()).toString()

    private fun layoutFor(server: NetworkServer, path: String, direct: String?): Pair<ViewMode, SortOrder> {
        val key = folderKey(server, path, direct)
        val prefs = settings.value
        val row = prefs.folderLayouts.find { it.startsWith("$key|") }?.split('|')
        val view = ViewMode.entries.find { it.name == row?.getOrNull(1) } ?: prefs.defaultViewMode
        val sort = SortOrder.entries.find { it.name == row?.getOrNull(2) } ?: prefs.defaultSortOrder
        return view to sort
    }

    private fun rememberLayout() {
        val state = _browserState.value
        val key = folderKey(state.server ?: return, state.currentPath, state.currentDirectUri)
        viewModelScope.launch { settingsRepo.saveFolderLayout(key, state.viewMode, state.sortOrder) }
    }

    fun openServer(server: NetworkServer, initialPath: String = "", initialDirectUri: String? = null) {
        val rootStack = browserStack(server, initialPath, initialDirectUri)
        val cleanPath = rootStack.last().path
        browserFloor = if (modern) rootStack.size else 1
        val (view, sort) = layoutFor(server, cleanPath, initialDirectUri)
        _browserState.update {
            it.copy(
                server = server,
                currentPath = cleanPath,
                currentDirectUri = initialDirectUri,
                navStack = rootStack,
                searchQuery = "",
                sortOrder = sort,
                viewMode = view,
                errorMessage = null
            )
        }
        loadCurrentDirectory(forceRefresh = false)
    }

    private fun openIptvGroup(groupKey: String) {
        stopLanDiscovery()
        closeBrowser()
        if (modern) {
            groupOrigin = Origin(_selectedSection.value, _searchOpen.value, _liveTab.value)
            _liveTab.value = LiveTab.BROWSE
            _searchOpen.value = false
        }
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
                playDirectItem(NetworkFileItem.video(favorite.fullUri, favorite.alias, favorite.path, NetworkProtocol.fromName(favorite.protocol), favorite.serverId))
                return@launch
            }
            val server = loadSavedServer(favorite.serverId)
            if (server != null) {
                openServer(server, favorite.path, initialDirectUri = favorite.fullUri)
            } else {
                val uri = favorite.fullUri.toUri()
                val protocol = NetworkProtocol.fromName(favorite.protocol)
                val fallbackServer = NetworkServer(
                    id = 0L,
                    name = favorite.alias,
                    protocol = protocol,
                    host = uri.host ?: favorite.alias,
                    port = uri.port.takeIf { it > 0 } ?: protocol.defaultPort
                )
                openServer(fallbackServer, "", initialDirectUri = favorite.fullUri)
            }
        }
    }

    fun openDirectory(item: NetworkFileItem, currentFocusedIndex: Int) {
        rememberScrollIndex(currentFocusedIndex, item.fullUri)
        val newEntry = BrowserStackEntry(
            label = item.name,
            path = item.path.trim('/'),
            directUri = item.fullUri
        )
        applyBrowserStack(_browserState.value.navStack + newEntry)
    }

    private fun applyBrowserStack(stack: List<BrowserStackEntry>) {
        val top = stack.last()
        val (view, sort) = layoutFor(_browserState.value.server ?: return, top.path, top.directUri)
        _browserState.update {
            it.copy(
                viewMode = view,
                sortOrder = sort,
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
        if (state.navStack.size <= browserFloor) {
            closeBrowser()
            return true
        }
        applyBrowserStack(state.navStack.dropLast(1))
        return true
    }

    fun navigateToBreadcrumb(index: Int) {
        val state = _browserState.value
        if (state.server == null || index < 0 || index >= state.navStack.size || index == state.navStack.lastIndex) return
        browserFloor = minOf(browserFloor, index + 1)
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
        val saved = scrollMemory[networkRepo.cacheKey(server, path, directUri)] ?: FolderFocus(0, null)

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

            // A search or sort can change while a NAS is responding or while sorting a large folder.
            suspend fun publish(items: List<NetworkFileItem>, refreshing: Boolean) {
                while (true) {
                    val filter = _browserState.value
                    val hidden = latestSettings.showHiddenFiles
                    val sorted = withContext(Dispatchers.Default) {
                        networkRepo.sortAndFilter(items, filter.sortOrder, hidden, filter.searchQuery)
                    }
                    val current = _browserState.value
                    if (filter.sortOrder != current.sortOrder || filter.searchQuery != current.searchQuery ||
                        hidden != latestSettings.showHiddenFiles) continue
                    updateIfSameDir {
                        it.copy(rawItems = items, visibleItems = sorted, isLoading = false,
                            isRefreshing = refreshing, errorMessage = null,
                            initialScrollIndex = saved.index, initialFocusUri = saved.uri)
                    }
                    return
                }
            }

            val cached = networkRepo.getCachedEntry(server, path, directUri)
            if (cached != null && cached.items.isNotEmpty()) {
                val fresh = !forceRefresh && System.currentTimeMillis() - cached.timestampMs in 0 until 300_000L
                publish(cached.items, refreshing = !fresh)
                if (fresh) return@launch
            } else {
                updateIfSameDir {
                    it.copy(rawItems = emptyList(), visibleItems = emptyList(), isLoading = true,
                        isRefreshing = false, errorMessage = null, initialScrollIndex = saved.index, initialFocusUri = saved.uri)
                }
            }
            val result = networkRepo.listDirectory(
                server, path, directUri = directUri, forceRefresh = true, reconnect = forceRefresh,
                // Show the empty folder now; the spinner stays while a sleeping drive is ruled out.
                onUnconfirmed = { publish(it, refreshing = true) }
            )
            result.onSuccess { items ->
                publish(items, refreshing = false)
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
                    latestSettings.showHiddenFiles == showHidden &&
                    cur.rawItems === items &&
                    cur.searchQuery == query &&
                    cur.sortOrder == sortOrder
                ) cur.copy(visibleItems = sorted) else cur
            }
        }
    }

    fun setSortOrder(sortOrder: SortOrder) {
        val snapshot = _browserState.value
        if (snapshot.sortOrder == sortOrder) return
        refilterCurrentDirectory(sortOrder = sortOrder, query = snapshot.searchQuery)
        rememberLayout()
    }

    fun toggleViewMode() {
        val next = if (_browserState.value.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
        _browserState.update { it.copy(viewMode = next) }
        rememberLayout()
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
        addedToast = addedToast(item.name)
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
            addedToast = addedToast(defaultAlias)
        )
    }

    fun moveFavorite(id: Long, direction: Int) {
        viewModelScope.launch {
            db.withTransaction {
                val dao = db.favoriteDao()
                val items = dao.getAll().toMutableList()
                val from = items.indexOfFirst { it.id == id }
                val to = from + direction
                if (from < 0 || to !in items.indices) return@withTransaction
                Collections.swap(items, from, to)
                val now = System.currentTimeMillis()
                items.forEachIndexed { index, item ->
                    if (index != item.sortOrder) dao.update(item.copy(sortOrder = index, updatedAtMs = now))
                }
            }
        }
    }

    fun renameFavorite(favorite: FavoriteEntity, newAlias: String) {
        val trimmed = newAlias.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            db.favoriteDao().update(favorite.copy(alias = trimmed, updatedAtMs = System.currentTimeMillis()))
            showToast(str(R.string.renamed_favorite, trimmed))
        }
    }

    fun removeFavorite(id: Long) {
        viewModelScope.launch {
            db.favoriteDao().deleteById(id)
            showToast(str(R.string.removed_from_favorites_plain))
        }
    }

    // --- Servers ---

    fun saveServer(server: NetworkServer, onSaved: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val id = db.serverDao().upsert(ServerEntity.fromModel(server))
            networkRepo.clearCache()
            withContext(Dispatchers.IO) { libraryIndex.forget(id) }
            NetBiosResolver.invalidate(server.host)
            showToast(str(R.string.saved_name, server.name))
            onSaved(id)
        }
    }

    fun deleteServer(serverId: Long) {
        viewModelScope.launch {
            db.serverDao().deleteById(serverId)
            withContext(Dispatchers.IO) { libraryIndex.forget(serverId) }
            networkRepo.clearCache()
            showToast(str(R.string.server_deleted))
        }
    }

    suspend fun testServerConnection(server: NetworkServer): Result<String> =
        networkRepo.testConnection(server)

    // --- Playback ---

    private fun orderedVideos(items: List<NetworkFileItem>, path: String): List<NetworkFileItem> {
        val videos = items.filter { it.isVideo }
        // Up Next must follow episode numbers even when the folder itself is sorted by
        // date/size (or lexicographically, where E10 sorts before E2).
        val episodes = videos.mapNotNull { video ->
            Episodes.parse(video.name, path)?.let { video.fullUri to it }
        }.toMap()
        return if (episodes.size >= 2 && episodes.size * 2 >= videos.size) {
            val (parsed, other) = videos.partition { episodes.containsKey(it.fullUri) }
            parsed.sortedWith(
                compareBy(
                    { episodes[it.fullUri]?.season ?: Int.MAX_VALUE },
                    { episodes[it.fullUri]?.number ?: Int.MAX_VALUE }
                )
            ) + other
        } else {
            videos
        }
    }

    fun playVideoFromBrowser(item: NetworkFileItem, forceStartFromBeginning: Boolean = false) {
        stopLanDiscovery()
        val state = _browserState.value
        val server = state.server
        val videoPlaylist = orderedVideos(state.visibleItems, state.currentPath)
        val index = videoPlaylist.indexOfFirst { it.fullUri == item.fullUri }.coerceAtLeast(0)
        val visibleIdx = state.visibleItems.indexOfFirst { it.fullUri == item.fullUri }
        if (visibleIdx >= 0) {
            rememberScrollIndex(visibleIdx)
            _browserState.update { it.copy(initialScrollIndex = visibleIdx, initialFocusUri = item.fullUri) }
        }
        val subtitles = if (server != null) {
            networkRepo.findSidecarSubtitles(server, state.currentPath, item.name, state.currentDirectUri)
        } else {
            emptyList()
        }

        viewModelScope.launch {
            val startPos = if (forceStartFromBeginning) 0L else savedPosition(db.watchHistoryDao().getByUri(item.fullUri))
            requestPlayback(PlaybackSession(
                currentItem = item,
                playlist = if (videoPlaylist.isEmpty()) listOf(item) else videoPlaylist,
                currentIndex = index,
                sidecarSubtitles = subtitles,
                startPositionMs = startPos,
                server = server,
                parentPath = state.currentPath,
                parentDirectUri = state.currentDirectUri
            ))
        }
    }

    private fun inferProtocolFromUri(uri: String): NetworkProtocol = when (uri.toUri().scheme?.lowercase()) {
        "ftp" -> NetworkProtocol.FTP
        "sftp" -> NetworkProtocol.SFTP
        "http", "https", "rtsp", "rtmp" -> NetworkProtocol.HTTP
        "upnp" -> NetworkProtocol.UPNP
        else -> NetworkProtocol.SMB
    }

    fun resolveResume(resume: Boolean?) {
        _resumeRequest.value = null
        decision?.complete(resume)
        decision = null
    }

    /** Where [history] stopped, or 0 when it was never started or was watched to the end. */
    private fun savedPosition(history: WatchHistoryEntity?): Long =
        if (history == null || history.completed) 0L else history.positionMs

    /** Starts [session], first asking whether to resume when the settings say so. False when the user backs out. */
    private suspend fun requestPlayback(session: PlaybackSession): Boolean {
        resolveResume(null)
        val position = PlaybackPolicy.resume(settings.value.resumeMode, session.startPositionMs, session.isIptv)
        val resume = if (position > 0 && settings.value.resumeMode == ResumeMode.ASK) {
            val answer = CompletableDeferred<Boolean?>()
            decision = answer
            _resumeRequest.value = session
            answer.await() ?: return false
        } else true
        startSession(session.copy(startPositionMs = if (resume) position else 0L))
        return true
    }

    /** Shows [session] in the player and remembers it for saving progress after the player closes. */
    private fun startSession(session: PlaybackSession) {
        lastPlaybackSession = session
        _playbackSession.value = session
        if (session.isIptv || (session.server == null && FileFormatUtils.isStreamUri(session.currentItem.fullUri))) {
            recordStreamHistory(session)
        }
    }

    private fun recordStreamHistory(session: PlaybackSession) {
        if (isVideoFileUrl(session.currentItem.fullUri)) return
        viewModelScope.launch {
            db.watchHistoryDao().upsert(
                WatchHistoryEntity(
                    uri = session.currentItem.fullUri,
                    title = session.currentItem.name,
                    serverId = session.currentItem.serverId,
                    parentPath = session.historyPath,
                    positionMs = 0L,
                    durationMs = 0L,
                    lastPlayedMs = System.currentTimeMillis(),
                    completed = false
                )
            )
        }
    }

    private suspend fun loadSavedServer(serverId: Long): NetworkServer? =
        if (serverId > 0L) db.serverDao().getById(serverId)?.toModel() else null

    fun playFromHistory(entry: WatchHistoryEntity) {
        stopLanDiscovery()
        viewModelScope.launch {
            val server = loadSavedServer(entry.serverId)
                ?: if (entry.uri.startsWith("smb://", true)) transientServerFromUri(entry.uri) else null
            val isLiveIptv = server == null && FileFormatUtils.isStreamUri(entry.uri)
            val item = NetworkFileItem.video(entry.uri, entry.title, entry.parentPath, server?.protocol ?: inferProtocolFromUri(entry.uri), entry.serverId)
            val parentUri = if (!isLiveIptv) entry.uri.substringBeforeLast('/', "").ifBlank { null } else null
            val parentPath = server?.let { browserStack(it, entry.parentPath, parentUri).last().path }
                ?: entry.parentPath
            if (!requestPlayback(PlaybackSession(
                currentItem = item,
                playlist = listOf(item),
                currentIndex = 0,
                sidecarSubtitles = emptyList(),
                startPositionMs = savedPosition(entry),
                server = server,
                parentPath = parentPath,
                parentDirectUri = parentUri,
                isIptv = isLiveIptv
            ))) return@launch

            // Hydrate the sibling folder playlist in the background so Up Next, Auto-Play Next,
            // and Previous/Next episode controls work seamlessly when resuming from Continue Watching.
            if (!isLiveIptv && server != null) {
                val dirResult = networkRepo.listDirectory(
                    server = server,
                    relativePath = parentPath,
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
                    val videoPlaylist = orderedVideos(sorted, parentPath)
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
        playDirectItem(NetworkFileItem.video(cleanUrl, resolvedTitle, "", NetworkProtocol.HTTP))
    }

    private fun playDirectItem(item: NetworkFileItem) {
        stopLanDiscovery()
        viewModelScope.launch {
            val isLiveIptv = FileFormatUtils.isStreamUri(item.fullUri)
            val startPos = if (isLiveIptv) 0L else savedPosition(db.watchHistoryDao().getByUri(item.fullUri))
            requestPlayback(PlaybackSession(
                currentItem = item,
                playlist = listOf(item),
                currentIndex = 0,
                sidecarSubtitles = emptyList(),
                startPositionMs = startPos,
                server = null,
                parentPath = "",
                isIptv = isLiveIptv
            ))
        }
    }

    private fun transientServerFromUri(uri: String, defaultHost: String = ""): NetworkServer {
        val parsed = uri.toUri()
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
        val scoped = channelLists.value.forPlayback(session)
        val index = if (scoped.channelListName != null || (session.isIptv && session.currentIndex < 0)) {
            channelStep(scoped.currentIndex, delta, scoped.playlist.size)
        } else session.currentIndex + delta
        return playInPlaylist(index)
    }

    fun playInPlaylist(targetIdx: Int): Boolean {
        val session = _playbackSession.value ?: return false
        val scoped = channelLists.value.forPlayback(session)
        val targetItem = scoped.playlist.getOrNull(targetIdx) ?: return false
        if (scoped.channelListName != null && targetItem.fullUri == session.currentItem.fullUri) return false
        val sourceIndex = if (scoped === session) targetIdx else session.playlist.indexOfFirst { it.fullUri == targetItem.fullUri }
        if (sourceIndex >= 0 && session.server == null && _selectedSection.value == NavSection.IPTV &&
            session.parentPath.isNotBlank() && _iptvState.value.selectedCountry == session.parentPath
        ) {
            rememberIptvChannelIndex(session.parentPath, sourceIndex, targetItem.fullUri)
        }
        val subtitles = session.server?.let {
            networkRepo.findSidecarSubtitles(it, session.parentPath, targetItem.name, session.parentDirectUri)
        } ?: emptyList()
        startSession(session.copy(
            currentItem = targetItem,
            currentIndex = sourceIndex,
            sidecarSubtitles = subtitles,
            startPositionMs = 0L,
            previousChannelItem = session.currentItem
        ))
        return true
    }

    fun playNextInPlaylist(): Boolean = stepPlaylist(+1)

    fun playPreviousInPlaylist(): Boolean = stepPlaylist(-1)

    fun recordChannelWatch(url: String, watchedMs: Long) {
        viewModelScope.launch { settingsRepo.recordChannelWatch(url, watchedMs) }
    }

    fun saveWatchProgress(positionMs: Long, durationMs: Long) {
        val session = _playbackSession.value ?: lastPlaybackSession ?: return
        val effectiveDuration = if (isLiveChannel(session) || durationMs <= 0L) 0L else durationMs
        val completed = if (effectiveDuration > 0L) PlaybackPolicy.completed(positionMs, effectiveDuration) else false
        val effectivePosition = if (effectiveDuration <= 0L || completed) 0L else positionMs
        viewModelScope.launch {
            db.watchHistoryDao().upsert(
                WatchHistoryEntity(
                    uri = session.currentItem.fullUri,
                    title = session.currentItem.name,
                    serverId = session.currentItem.serverId,
                    parentPath = session.historyPath,
                    positionMs = effectivePosition,
                    durationMs = effectiveDuration,
                    lastPlayedMs = System.currentTimeMillis(),
                    completed = completed
                )
            )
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

    private suspend fun forgetPicture(uri: String) = withContext(Dispatchers.IO) {
        VideoFrames.delete(getApplication(), uri)
    }

    fun removeFromHistory(entry: WatchHistoryEntity) {
        viewModelScope.launch {
            db.watchHistoryDao().deleteByUri(entry.uri)
            forgetPicture(entry.uri)
            showToast(str(R.string.removed_from_continue, entry.title))
        }
    }

    fun removeRecentChannel(entry: WatchHistoryEntity) {
        viewModelScope.launch {
            db.watchHistoryDao().deleteByUri(entry.uri)
            showToast(str(R.string.removed_from_recent, entry.title))
        }
    }

    /** Forgets the channels only; videos and how channels are sorted stay as they are. */
    fun clearRecentChannels() {
        viewModelScope.launch {
            val dao = db.watchHistoryDao()
            dao.getAll().filter { it.durationMs <= 0L && it.serverId <= 0L && FileFormatUtils.isStreamUri(it.uri) }
                .forEach { dao.deleteByUri(it.uri) }
            showToast(str(R.string.recent_cleared))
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
            forgetPicture(item.fullUri)
            onDeleted()
            if (_browserState.value.server != null) refreshCurrentDirectory()
            showToast(str(R.string.deleted_name, item.name))
        }.onFailure { err ->
            showToast(str(R.string.delete_failed, err.message ?: str(R.string.delete_failed_default)))
        }
    }

    fun deleteFromHistory(entry: WatchHistoryEntity) {
        viewModelScope.launch {
            val parsed = entry.uri.toUri()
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

            deleteItemAndCleanup(server, NetworkFileItem.video(entry.uri, entry.title, relativeFilePath, server.protocol, server.id))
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
            val existing = db.watchHistoryDao().getByUri(item.fullUri)
            if (watched) {
                // Preserve any real playback timestamp so manually marking an item
                // watched does not push it to the top of Continue Watching.
                db.watchHistoryDao().upsert(
                    WatchHistoryEntity(
                        uri = item.fullUri,
                        title = item.name,
                        serverId = item.serverId,
                        parentPath = _browserState.value.currentPath,
                        positionMs = 0L,
                        durationMs = existing?.durationMs?.takeIf { it > 1L } ?: 1L,
                        lastPlayedMs = existing?.lastPlayedMs ?: 0L,
                        completed = true
                    )
                )
            } else if (existing != null && existing.durationMs <= 1L) {
                // Synthetic "marked watched" entry: remove it entirely.
                db.watchHistoryDao().deleteByUri(item.fullUri)
                forgetPicture(item.fullUri)
            } else if (existing != null) {
                // Keep real resume data, but clear the completed state.
                db.watchHistoryDao().upsert(existing.copy(completed = false, positionMs = 0L))
            }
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
                browser.server == closingSession.server &&
                browser.currentPath == closingSession.parentPath &&
                browser.currentDirectUri == closingSession.parentDirectUri
            if (sameFolderOpen) {
                val itemIdx = browser.visibleItems.indexOfFirst { it.fullUri == closingSession.currentItem.fullUri }
                if (itemIdx >= 0) {
                    rememberScrollIndex(itemIdx)
                    _browserState.update { it.copy(initialScrollIndex = itemIdx, initialFocusUri = closingSession.currentItem.fullUri) }
                }
            } else if (!modern) { // The new layout stays on the page the video was started from.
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
    }

    override fun onCleared() {
        super.onCleared()
        stopLanDiscovery()
    }

    // --- Settings ---

    override fun <T> setPref(key: Preferences.Key<T>, value: T) {
        viewModelScope.launch { settingsRepo.set(key, value) }
    }

    fun setPasswordProtectEnabled(enabled: Boolean) = viewModelScope.launch {
        latestSettings = latestSettings.copy(passwordProtectEnabled = enabled)
        settingsRepo.setPasswordProtectEnabled(enabled)
        if (!enabled) _isAppUnlocked.value = true
        showToast(str(if (enabled) R.string.password_protection_enabled else R.string.password_protection_disabled))
    }

    fun setAppPassword(password: String) = viewModelScope.launch {
        val stored = if (password.isBlank()) "" else withContext(Dispatchers.Default) { PasswordHasher.hash(password) }
        val autoEnable = stored.isNotBlank()
        latestSettings = latestSettings.copy(
            appPassword = stored,
            passwordProtectEnabled = autoEnable
        )
        settingsRepo.setAppPassword(stored)
        settingsRepo.setPasswordProtectEnabled(autoEnable)
        if (!autoEnable) _isAppUnlocked.value = true
        showToast(str(if (autoEnable) R.string.password_saved_enabled else R.string.password_cleared_disabled))
    }

    suspend fun tryUnlockApp(input: String): Boolean {
        val stored = latestSettings.appPassword
        val ok = withContext(Dispatchers.Default) { PasswordHasher.verify(input, stored) }
        if (ok) {
            _isAppUnlocked.value = true
            // Migrate plaintext passwords written by earlier versions.
            if (stored.isNotBlank() && !PasswordHasher.isHashed(stored)) {
                // Not tied to the caller: the lock screen leaves as soon as the app unlocks.
                viewModelScope.launch {
                    val hashed = withContext(Dispatchers.Default) { PasswordHasher.hash(input) }
                    if (latestSettings.appPassword != stored) return@launch // changed meanwhile
                    latestSettings = latestSettings.copy(appPassword = hashed)
                    settingsRepo.setAppPassword(hashed)
                }
            }
        }
        return ok
    }

    fun lockAppIfProtected() {
        if (ExternalActivityGuard.isActive) return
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
            db.watchHistoryDao().clearAll()
            settingsRepo.clearChannelWatch()
            withContext(Dispatchers.IO) { VideoFrames.clear(getApplication()) }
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
