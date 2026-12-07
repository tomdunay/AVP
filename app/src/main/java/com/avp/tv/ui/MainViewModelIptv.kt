package com.avp.tv.ui

import androidx.lifecycle.viewModelScope
import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// IPTV: playlist loading, country/channel selection, stream checks, pin/hide/favorite and custom M3U URLs.
// Split out of MainViewModel.kt; these are extensions so call sites are unchanged.

// --- IPTV ---

fun MainViewModel.loadIptv(forceRefresh: Boolean = false) {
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

internal fun MainViewModel.autoRefreshIptvInBackground() {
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

fun MainViewModel.selectIptvCountry(country: String?, fromGridIndex: Int? = null) {
    cancelStreamCheck()
    _iptvState.update {
        it.copy(
            selectedCountry = country,
            searchQuery = "",
            savedCountryGridIndex = fromGridIndex ?: it.savedCountryGridIndex
        )
    }
}

fun MainViewModel.cancelStreamCheck() {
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

fun MainViewModel.checkActiveCountryStreams() {
    if (_iptvState.value.isCheckingStreams) {
        cancelStreamCheck()
        showToast("Stream check cancelled")
        return
    }
    val group = _iptvState.value.activeCountryGroup ?: return
    val hidden = latestSettings.hiddenIptvChannels
    val targets = group.channels.filter { it.streamUrl !in hidden }
    if (targets.isEmpty()) {
        showToast("No visible channels to check")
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
                            if (done % 5 == 0 || done == total) {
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
            val persistedSnapshot = synchronized(deadChannelTimestamps) {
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
            showToast("Checked $total streams: ${finalAlive.size} alive, ${finalDead.size} offline")
        } finally {
            if (_iptvState.value.isCheckingStreams) {
                _iptvState.update { it.copy(isCheckingStreams = false) }
            }
        }
    }
}

fun MainViewModel.hideOfflineChannelsInActiveCountry() {
    val group = _iptvState.value.activeCountryGroup ?: return
    val dead = _iptvState.value.deadChannelUrls
    val toHide = group.channels
        .map { it.streamUrl }
        .filter { it in dead && it !in latestSettings.hiddenIptvChannels }
    if (toHide.isEmpty()) return
    viewModelScope.launch {
        settingsRepo.hideIptvChannels(toHide)
        showToast("Hid ${toHide.size} offline channel${if (toHide.size == 1) "" else "s"}")
        scheduleBackgroundSync()
    }
}

fun MainViewModel.reportDeadIptvChannel(streamUrl: String) {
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

fun MainViewModel.toggleHideIptvChannel(channel: IptvChannel) {
    viewModelScope.launch {
        val hidden = settingsRepo.toggleHiddenIptvChannel(channel.streamUrl)
        showToast(if (hidden) "Hidden '${channel.name}'" else "Unhidden '${channel.name}'")
        scheduleBackgroundSync()
    }
}

fun MainViewModel.toggleShowHiddenIptvChannels() {
    _iptvState.update { it.copy(showHiddenChannels = !it.showHiddenChannels) }
}

fun MainViewModel.unhideAllIptvChannels() {
    viewModelScope.launch {
        settingsRepo.unhideAllIptvChannels()
        _iptvState.update { it.copy(showHiddenChannels = false) }
        showToast("All hidden IPTV channels restored")
        scheduleBackgroundSync()
    }
}

fun MainViewModel.rememberIptvChannelIndex(country: String, index: Int) {
    _iptvState.update {
        it.copy(savedChannelIndexByCountry = it.savedChannelIndexByCountry + (country to index))
    }
}

fun MainViewModel.selectIptvCategory(category: String?) {
    val country = _iptvState.value.selectedCountry ?: return
    _iptvState.update {
        it.copy(
            selectedCategoryByCountry = it.selectedCategoryByCountry + (country to category),
            savedChannelIndexByCountry = it.savedChannelIndexByCountry + (country to 0)
        )
    }
}

fun MainViewModel.updateIptvSearch(query: String) {
    _iptvState.update { it.copy(searchQuery = query) }
}

fun MainViewModel.playIptvChannel(channel: IptvChannel, siblingChannels: List<IptvChannel>, clickedIndex: Int) {
    stopLanDiscovery()
    cancelStreamCheck()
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

fun MainViewModel.switchToPlaylistIndex(targetIndex: Int): Boolean {
    val session = _playbackSession.value ?: return false
    if (targetIndex !in session.playlist.indices || targetIndex == session.currentIndex) return false
    val targetItem = session.playlist[targetIndex]
    if (session.isIptv && session.parentPath.isNotBlank()) {
        rememberIptvChannelIndex(session.parentPath, targetIndex)
    }
    val subtitles = session.server?.let {
        networkRepo.findSidecarSubtitles(it, session.parentPath, targetItem.name)
    } ?: emptyList()
    _playbackSession.value = session.copy(
        currentItem = targetItem,
        currentIndex = targetIndex,
        sidecarSubtitles = subtitles,
        startPositionMs = 0L,
        previousChannelItem = session.currentItem
    )
    return true
}

fun MainViewModel.jumpToLastChannel(): Boolean {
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

fun MainViewModel.toggleFavoriteIptvCountry(country: String) {
    val uri = "iptv-country://$country"
    viewModelScope.launch {
        val existing = db.favoriteDao().getByUri(uri)
        if (existing != null) {
            db.favoriteDao().deleteById(existing.id)
            syncManager.recordFavoriteDeleted(uri)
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
            syncManager.recordFavoriteAdded(uri)
            showToast("Added '$country' to Favorites")
        }
        scheduleBackgroundSync()
    }
}

fun MainViewModel.togglePinIptvCountryToTop(country: String) {
    viewModelScope.launch {
        val pinned = settingsRepo.togglePinnedIptvCountry(country)
        showToast(if (pinned) "Pinned '$country' to top" else "Unpinned '$country' from top")
        scheduleBackgroundSync()
    }
}

fun MainViewModel.togglePinIptvChannelToTop(channel: IptvChannel) {
    viewModelScope.launch {
        val pinned = settingsRepo.togglePinnedIptvChannel(channel.streamUrl)
        showToast(if (pinned) "Pinned '${channel.name}' to top" else "Unpinned '${channel.name}' from top")
        scheduleBackgroundSync()
    }
}

fun MainViewModel.toggleFavoriteIptvChannel(channel: IptvChannel) {
    viewModelScope.launch {
        val existing = db.favoriteDao().getByUri(channel.streamUrl)
        if (existing != null) {
            db.favoriteDao().deleteById(existing.id)
            syncManager.recordFavoriteDeleted(channel.streamUrl)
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
            syncManager.recordFavoriteAdded(channel.streamUrl)
            showToast("Pinned '${channel.name}' to Favorites")
        }
        scheduleBackgroundSync()
    }
}

fun MainViewModel.addCustomIptvUrl(url: String) {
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
