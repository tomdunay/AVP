package com.avp.tv.ui

import androidx.lifecycle.viewModelScope
import com.avp.tv.data.db.ServerEntity
import com.avp.tv.data.model.ColorPreset
import com.avp.tv.data.model.DeinterlaceMode
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.HwDecodingMode
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.model.ResumeMode
import com.avp.tv.data.model.SharpeningLevel
import com.avp.tv.data.model.SortOrder
import com.avp.tv.data.model.ViewMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Multi-TV sync, settings setters, app password lock, and cache/history maintenance.
// Split out of MainViewModel.kt; these are extensions so call sites are unchanged.

// --- Multi-TV Sync ---

fun MainViewModel.setSyncEnabled(enabled: Boolean) {
    viewModelScope.launch {
        latestSettings = latestSettings.copy(syncEnabled = enabled)
        settingsRepo.setSyncEnabled(enabled)
        if (enabled) {
            syncNow(silent = false)
        } else {
            _syncStatusText.value = "Sync disabled"
            showToast("Multi-TV Sync disabled")
        }
    }
}

fun MainViewModel.setSyncTarget(serverId: Long, folderPath: String) {
    viewModelScope.launch {
        val clean = folderPath.trim().trim('/', '\\')
        latestSettings = latestSettings.copy(syncServerId = serverId, syncFolderPath = clean)
        settingsRepo.setSyncTarget(serverId, clean)
        showToast("Sync folder updated")
        if (latestSettings.syncEnabled) {
            syncNow(silent = false)
        }
    }
}

suspend fun MainViewModel.browseSyncSubfolders(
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

fun MainViewModel.selectSyncFolder(server: NetworkServer, folderPath: String) {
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
        showToast("Sync folder set to ${server.name}/${clean.ifBlank { server.shareName }}")
        if (latestSettings.syncEnabled) {
            syncNow(silent = false)
        }
    }
}

fun MainViewModel.syncNow(silent: Boolean = false) {
    if (_isSyncing.value) return
    viewModelScope.launch {
        _isSyncing.value = true
        _syncStatusText.value = "Syncing..."
        val result = syncManager.syncNow(latestSettings)
        _isSyncing.value = false
        result.onSuccess { summary ->
            val msg = "Synced ${summary.watchHistoryCount} watched, ${summary.favoritesCount} favorites, ${summary.pinnedCount} pins via ${summary.serverName}"
            _syncStatusText.value = msg
            if (!silent) showToast(msg)
        }.onFailure { err ->
            val msg = "Sync failed: ${err.message ?: "Check SMB share & folder"}"
            _syncStatusText.value = msg
            if (!silent) showToast(msg)
        }
    }
}

internal fun MainViewModel.scheduleBackgroundSync() {
    if (!latestSettings.syncEnabled) return
    autoSyncJob?.cancel()
    autoSyncJob = viewModelScope.launch {
        delay(3_000L)
        syncNow(silent = true)
    }
}

// --- Settings ---

fun MainViewModel.setHwDecodingMode(mode: HwDecodingMode) = viewModelScope.launch { settingsRepo.setHwDecodingMode(mode) }
fun MainViewModel.setNetworkCacheMs(ms: Int) = viewModelScope.launch { settingsRepo.setNetworkCacheMs(ms) }
fun MainViewModel.setIptvBufferMs(ms: Int) = viewModelScope.launch { settingsRepo.setIptvBufferMs(ms) }
fun MainViewModel.setAudioPassthrough(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAudioPassthrough(enabled) }
fun MainViewModel.setSkipIntervalSeconds(sec: Int) = viewModelScope.launch { settingsRepo.setSkipIntervalSeconds(sec) }
fun MainViewModel.setResumeMode(mode: ResumeMode) = viewModelScope.launch { settingsRepo.setResumeMode(mode) }
fun MainViewModel.setAutoPlayNext(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAutoPlayNext(enabled) }
fun MainViewModel.setDefaultViewMode(mode: ViewMode) = viewModelScope.launch { settingsRepo.setDefaultViewMode(mode) }
fun MainViewModel.setDefaultSortOrder(order: SortOrder) = viewModelScope.launch { settingsRepo.setDefaultSortOrder(order) }
fun MainViewModel.setShowHiddenFiles(show: Boolean) = viewModelScope.launch { settingsRepo.setShowHiddenFiles(show) }
fun MainViewModel.setShowAlphabetOverlay(show: Boolean) = viewModelScope.launch { settingsRepo.setShowAlphabetOverlay(show) }
fun MainViewModel.setSharpeningLevel(level: SharpeningLevel) = viewModelScope.launch { settingsRepo.setSharpeningLevel(level) }
fun MainViewModel.setDebandingEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepo.setDebandingEnabled(enabled) }
fun MainViewModel.setColorPreset(preset: ColorPreset) = viewModelScope.launch { settingsRepo.setColorPreset(preset) }
fun MainViewModel.setDeinterlaceMode(mode: DeinterlaceMode) = viewModelScope.launch { settingsRepo.setDeinterlaceMode(mode) }
fun MainViewModel.setAutoFrameRateMatch(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAutoFrameRateMatch(enabled) }
fun MainViewModel.setNetflixButtonLaunchAvp(enabled: Boolean) = viewModelScope.launch {
    latestSettings = latestSettings.copy(netflixButtonLaunchAvp = enabled)
    settingsRepo.setNetflixButtonLaunchAvp(enabled)
    showToast(if (enabled) "Netflix button shortcut enabled" else "Netflix button shortcut disabled")
}
fun MainViewModel.setIptvChannelGridView(isGrid: Boolean) = viewModelScope.launch {
    latestSettings = latestSettings.copy(iptvChannelGridView = isGrid)
    settingsRepo.setIptvChannelGridView(isGrid)
}
fun MainViewModel.setPasswordProtectEnabled(enabled: Boolean) = viewModelScope.launch {
    val now = System.currentTimeMillis()
    latestSettings = latestSettings.copy(passwordProtectEnabled = enabled, passwordUpdatedAtMs = now)
    settingsRepo.setPasswordProtectEnabled(enabled)
    if (!enabled) _isAppUnlocked.value = true
    showToast(if (enabled) "Password protection enabled" else "Password protection disabled")
    scheduleBackgroundSync()
}
fun MainViewModel.setAppPassword(password: String) = viewModelScope.launch {
    val autoEnable = password.isNotBlank()
    val now = System.currentTimeMillis()
    latestSettings = latestSettings.copy(
        appPassword = password,
        passwordProtectEnabled = autoEnable,
        passwordUpdatedAtMs = now
    )
    settingsRepo.setAppPassword(password)
    settingsRepo.setPasswordProtectEnabled(autoEnable)
    if (!autoEnable) _isAppUnlocked.value = true
    showToast(if (autoEnable) "Password saved & protection enabled" else "Password cleared & protection disabled")
    scheduleBackgroundSync()
}
fun MainViewModel.tryUnlockApp(input: String): Boolean {
    val ok = input == latestSettings.appPassword
    if (ok) {
        _isAppUnlocked.value = true
    }
    return ok
}
fun MainViewModel.lockAppIfProtected() {
    val s = latestSettings
    if (s.passwordProtectEnabled && s.appPassword.isNotBlank()) {
        _isAppUnlocked.value = false
    }
}
fun MainViewModel.resetEnhancements() = viewModelScope.launch {
    settingsRepo.resetEnhancements()
    showToast("Video enhancements reset")
}

fun MainViewModel.clearDirectoryCache() {
    networkRepo.clearCache()
    showToast("Directory cache cleared")
}

fun MainViewModel.clearWatchHistory() {
    viewModelScope.launch {
        db.watchHistoryDao().clearAll()
        showToast("Watch history cleared")
    }
}
