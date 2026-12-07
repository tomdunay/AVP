package com.avp.tv.ui

import androidx.lifecycle.viewModelScope
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.model.ResumeMode
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// Playback: starting videos/streams, playlist next/previous, resume progress, watch history and deleting/marking items.
// Split out of MainViewModel.kt; these are extensions so call sites are unchanged.

// --- Playback ---

fun MainViewModel.playVideoFromBrowser(item: NetworkFileItem, forceStartFromBeginning: Boolean = false) {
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

fun MainViewModel.playFromHistory(entry: WatchHistoryEntity) {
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

fun MainViewModel.playDirectUrl(url: String, title: String = "") {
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

internal fun MainViewModel.playDirectItem(item: NetworkFileItem) {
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

fun MainViewModel.playNextInPlaylist(): Boolean {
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
        startPositionMs = 0L,
        previousChannelItem = session.currentItem
    )
    return true
}

fun MainViewModel.playPreviousInPlaylist(): Boolean {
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
        startPositionMs = 0L,
        previousChannelItem = session.currentItem
    )
    return true
}

fun MainViewModel.saveWatchProgress(positionMs: Long, durationMs: Long) {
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

fun MainViewModel.openFolderFromHistory(entry: WatchHistoryEntity) {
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

fun MainViewModel.deleteFromHistory(entry: WatchHistoryEntity) {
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
            db.favoriteDao().deleteByUri(entry.uri)
            syncManager.recordFavoriteDeleted(entry.uri)
            if (_browserState.value.server != null) {
                refreshCurrentDirectory()
            }
            scheduleBackgroundSync()
            showToast("Deleted '${entry.title}'")
        }.onFailure { err ->
            showToast("Delete failed: ${err.message ?: "Permission denied or unsupported share"}")
        }
    }
}

fun MainViewModel.deleteNetworkItem(item: NetworkFileItem) {
    val server = _browserState.value.server ?: return
    viewModelScope.launch {
        showToast("Deleting '${item.name}'...")
        val result = networkRepo.deleteItem(server, item)
        result.onSuccess {
            db.favoriteDao().deleteByUri(item.fullUri)
            db.watchHistoryDao().deleteByUri(item.fullUri)
            syncManager.recordFavoriteDeleted(item.fullUri)
            _browserState.update { state ->
                val updatedRaw = state.rawItems.filterNot { it.id == item.id || it.fullUri == item.fullUri }
                val updatedVisible = state.visibleItems.filterNot { it.id == item.id || it.fullUri == item.fullUri }
                state.copy(rawItems = updatedRaw, visibleItems = updatedVisible)
            }
            refreshCurrentDirectory()
            scheduleBackgroundSync()
            showToast("Deleted '${item.name}'")
        }.onFailure { err ->
            showToast("Delete failed: ${err.message ?: "Permission denied or unsupported share"}")
        }
    }
}

fun MainViewModel.markItemWatched(item: NetworkFileItem, watched: Boolean) {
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
        scheduleBackgroundSync()
    }
}

fun MainViewModel.closePlayer() {
    _playbackSession.value = null
    scheduleBackgroundSync()
}
