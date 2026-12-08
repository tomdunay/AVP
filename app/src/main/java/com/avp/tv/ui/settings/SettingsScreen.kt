package com.avp.tv.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.avp.tv.ui.theme.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.model.ColorPreset
import com.avp.tv.data.model.DeinterlaceMode
import com.avp.tv.data.model.DiscoveredDevice
import com.avp.tv.data.model.HwDecodingMode
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.model.ResumeMode
import com.avp.tv.data.model.SharpeningLevel
import com.avp.tv.data.model.SortOrder
import com.avp.tv.data.model.ViewMode
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.service.AvpRemoteButtonService
import com.avp.tv.ui.NavSection
import com.avp.tv.ui.theme.AvpColors

private val CACHE_OPTIONS = listOf(500, 1000, 1500, 2500, 4000, 6000)
private val IPTV_BUFFER_OPTIONS = listOf(2500, 4000, 6000, 10000, 15000)
private val SKIP_OPTIONS = listOf(5, 10, 15, 30, 60)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    servers: List<NetworkServer>,
    discoveredDevices: List<DiscoveredDevice>,
    isSyncing: Boolean,
    syncStatusText: String?,
    onBrowseSyncFolders: suspend (NetworkServer, String, String?) -> Result<List<NetworkFileItem>>,
    onSelectSyncFolder: (NetworkServer, String) -> Unit,
    onSetHwDecoding: (HwDecodingMode) -> Unit,
    onSetNetworkCache: (Int) -> Unit,
    onSetIptvBuffer: (Int) -> Unit,
    onSetAudioPassthrough: (Boolean) -> Unit,
    onSetSkipInterval: (Int) -> Unit,
    onSetResumeMode: (ResumeMode) -> Unit,
    onSetAutoPlayNext: (Boolean) -> Unit,
    onSetDefaultViewMode: (ViewMode) -> Unit,
    onSetDefaultSortOrder: (SortOrder) -> Unit,
    onSetShowHiddenFiles: (Boolean) -> Unit,
    onSetShowAlphabetOverlay: (Boolean) -> Unit,
    onSetPasswordProtectEnabled: (Boolean) -> Unit,
    onSetAppPassword: (String) -> Unit,
    onSetSyncEnabled: (Boolean) -> Unit,
    onSetSyncTarget: (Long, String) -> Unit,
    onSyncNow: () -> Unit,
    onSetNetflixButtonLaunchAvp: (Boolean) -> Unit,
    onSetCustomStartScreenEnabled: (Boolean) -> Unit,
    onSetCustomStartScreen: (String) -> Unit,
    onSetSharpening: (SharpeningLevel) -> Unit,
    onSetDebanding: (Boolean) -> Unit,
    onSetColorPreset: (ColorPreset) -> Unit,
    onSetDeinterlace: (DeinterlaceMode) -> Unit,
    onSetAutoFrameRate: (Boolean) -> Unit,
    onResetEnhancements: () -> Unit,
    onClearCache: () -> Unit,
    onClearHistory: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var accessibilityActive by remember { mutableStateOf(AvpRemoteButtonService.isServiceEnabled(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessibilityActive = AvpRemoteButtonService.isServiceEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var showSyncFolderDialog by remember { mutableStateOf(false) }
    val smbServers = remember(servers, discoveredDevices) {
        val saved = servers.filter { it.protocol == NetworkProtocol.SMB }
        val savedHosts = saved.map { it.host.lowercase() }.toSet()
        val discovered = discoveredDevices
            .filter { it.protocol == NetworkProtocol.SMB && it.host.lowercase() !in savedHosts }
            .map { dev ->
                NetworkServer(
                    id = 0L,
                    name = dev.name,
                    protocol = NetworkProtocol.SMB,
                    host = dev.host,
                    port = dev.port
                )
            }
        saved + discovered
    }
    val activeSyncServer = remember(smbServers, settings.syncServerId) {
        smbServers.firstOrNull { it.id > 0L && it.id == settings.syncServerId }
            ?: smbServers.firstOrNull {
                it.name.contains("READYSHARE", ignoreCase = true) ||
                    it.host.contains("READYSHARE", ignoreCase = true)
            }
            ?: smbServers.firstOrNull()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(horizontal = 32.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 44.dp)
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.displaySmall, color = AvpColors.TextPrimary)
            Text(
                "LibVLC playback engine, navigation speed, and cache controls",
                style = MaterialTheme.typography.bodyMedium,
                color = AvpColors.TextSecondary
            )
            Spacer(Modifier.height(10.dp))
        }

        // --- Startup Screen ---
        item { SectionHeader("STARTUP") }

        item {
            SettingToggleRow(
                title = "Custom Start Screen",
                subtitle = "Choose which menu tab AVP opens to on launch (OFF = default Network)",
                checked = settings.customStartScreenEnabled,
                onClick = { onSetCustomStartScreenEnabled(!settings.customStartScreenEnabled) }
            )
        }

        if (settings.customStartScreenEnabled) {
            item {
                val activeStart = NavSection.entries.firstOrNull { it.name == settings.customStartScreen }
                    ?: NavSection.NETWORK
                SettingCycleRow(
                    title = "Start Screen",
                    subtitle = "Screen opened automatically when AVP launches",
                    value = activeStart.label,
                    accent = AvpColors.Secondary,
                    onClick = {
                        val next = NavSection.entries[(activeStart.ordinal + 1) % NavSection.entries.size]
                        onSetCustomStartScreen(next.name)
                    }
                )
            }
        }

        // --- Playback Engine (LibVLC) ---
        item { SectionHeader("VLC PLAYBACK ENGINE") }

        item {
            SettingCycleRow(
                title = "Hardware Acceleration",
                subtitle = "MediaCodec GPU decoding for smooth 4K/HEVC playback",
                value = settings.hwDecodingMode.label,
                onClick = {
                    val next = HwDecodingMode.entries[(settings.hwDecodingMode.ordinal + 1) % HwDecodingMode.entries.size]
                    onSetHwDecoding(next)
                }
            )
        }

        item {
            SettingCycleRow(
                title = "LAN Network Buffer Cache",
                subtitle = "For local SMB / NAS shares (lower = faster seeking)",
                value = "${settings.networkCacheMs} ms",
                onClick = {
                    val curIdx = CACHE_OPTIONS.indexOf(settings.networkCacheMs).let { if (it < 0) 2 else it }
                    onSetNetworkCache(CACHE_OPTIONS[(curIdx + 1) % CACHE_OPTIONS.size])
                }
            )
        }

        item {
            SettingCycleRow(
                title = "Live IPTV Read-Ahead Buffer",
                subtitle = "Extra cushion for internet IPTV streams to absorb server hiccups",
                value = "${settings.iptvBufferMs} ms",
                onClick = {
                    val curIdx = IPTV_BUFFER_OPTIONS.indexOf(settings.iptvBufferMs).let { if (it < 0) 2 else it }
                    onSetIptvBuffer(IPTV_BUFFER_OPTIONS[(curIdx + 1) % IPTV_BUFFER_OPTIONS.size])
                }
            )
        }

        item {
            SettingToggleRow(
                title = "HDMI Audio Passthrough",
                subtitle = "Pass AC3 / E-AC3 / DTS bitstreams directly to AV receiver",
                checked = settings.audioPassthrough,
                onClick = { onSetAudioPassthrough(!settings.audioPassthrough) }
            )
        }

        item {
            SettingCycleRow(
                title = "D-Pad Skip Interval",
                subtitle = "Seconds jumped on Left / Right press during playback",
                value = "${settings.skipIntervalSeconds}s",
                onClick = {
                    val curIdx = SKIP_OPTIONS.indexOf(settings.skipIntervalSeconds).let { if (it < 0) 1 else it }
                    onSetSkipInterval(SKIP_OPTIONS[(curIdx + 1) % SKIP_OPTIONS.size])
                }
            )
        }

        item {
            SettingCycleRow(
                title = "Resume Behavior",
                subtitle = "Automatically continue partially watched videos",
                value = settings.resumeMode.label,
                onClick = {
                    val next = ResumeMode.entries[(settings.resumeMode.ordinal + 1) % ResumeMode.entries.size]
                    onSetResumeMode(next)
                }
            )
        }

        item {
            SettingToggleRow(
                title = "Auto-Play Next Video",
                subtitle = "Automatically start the next video in the same folder when playback ends",
                checked = settings.autoPlayNext,
                onClick = { onSetAutoPlayNext(!settings.autoPlayNext) }
            )
        }

        // --- Video Enhancements ---
        item { SectionHeader("VIDEO ENHANCEMENTS") }

        item {
            SettingCycleRow(
                title = "Sharpening",
                subtitle = "Edge detail enhancement for soft or lower-resolution video",
                value = settings.sharpeningLevel.label,
                accent = if (settings.sharpeningLevel != SharpeningLevel.OFF) AvpColors.Secondary else AvpColors.Primary,
                onClick = {
                    val next = SharpeningLevel.entries[(settings.sharpeningLevel.ordinal + 1) % SharpeningLevel.entries.size]
                    onSetSharpening(next)
                }
            )
        }

        item {
            SettingToggleRow(
                title = "Cinema Audio Clarity",
                subtitle = "LibVLC equalizer boosting dialogue and warm bass",
                checked = settings.debandingEnabled,
                onClick = { onSetDebanding(!settings.debandingEnabled) }
            )
        }

        item {
            SettingCycleRow(
                title = "Color Preset",
                subtitle = "Adjust contrast and saturation profile",
                value = settings.colorPreset.label,
                accent = if (settings.colorPreset != ColorPreset.STANDARD) AvpColors.Secondary else AvpColors.Primary,
                onClick = {
                    val next = ColorPreset.entries[(settings.colorPreset.ordinal + 1) % ColorPreset.entries.size]
                    onSetColorPreset(next)
                }
            )
        }

        item {
            SettingCycleRow(
                title = "Deinterlace Mode",
                subtitle = "Smooths interlaced 1080i / 480i broadcast and IPTV feeds",
                value = settings.deinterlaceMode.label,
                onClick = {
                    val next = DeinterlaceMode.entries[(settings.deinterlaceMode.ordinal + 1) % DeinterlaceMode.entries.size]
                    onSetDeinterlace(next)
                }
            )
        }

        item {
            SettingToggleRow(
                title = "Auto Frame-Rate Match",
                subtitle = "Matches TV HDMI refresh rate to video FPS for zero judder",
                checked = settings.autoFrameRateMatch,
                onClick = { onSetAutoFrameRate(!settings.autoFrameRateMatch) }
            )
        }

        if (settings.activeEnhancementCount > 0) {
            item {
                SettingCycleRow(
                    title = "Reset Video Enhancements",
                    subtitle = "Restore all picture enhancements back to defaults",
                    value = "Reset",
                    accent = AvpColors.Danger,
                    onClick = onResetEnhancements
                )
            }
        }

        // --- Navigation & UI ---
        item { SectionHeader("FILE BROWSER & SPEED") }

        item {
            SettingCycleRow(
                title = "Default View Mode",
                subtitle = "Compact List is fastest for large libraries",
                value = settings.defaultViewMode.label,
                onClick = {
                    val next = if (settings.defaultViewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
                    onSetDefaultViewMode(next)
                }
            )
        }

        item {
            SettingCycleRow(
                title = "Default Sort Order",
                subtitle = "Applied automatically when opening network folders",
                value = settings.defaultSortOrder.label,
                onClick = {
                    val next = SortOrder.entries[(settings.defaultSortOrder.ordinal + 1) % SortOrder.entries.size]
                    onSetDefaultSortOrder(next)
                }
            )
        }

        item {
            SettingToggleRow(
                title = "Fast-Scroll Letter Overlay",
                subtitle = "Show floating A–Z letter indicator while scrolling quickly",
                checked = settings.showAlphabetOverlay,
                onClick = { onSetShowAlphabetOverlay(!settings.showAlphabetOverlay) }
            )
        }

        item {
            SettingToggleRow(
                title = "Show Hidden Files",
                subtitle = "Display dot-files (e.g. .DS_Store, .hidden) in folders",
                checked = settings.showHiddenFiles,
                onClick = { onSetShowHiddenFiles(!settings.showHiddenFiles) }
            )
        }

        // --- Multi-TV Household Sync ---
        item { SectionHeader("MULTI-TV SYNC (ROUTER / NAS SHARE)") }

        item {
            SettingToggleRow(
                title = "Auto-Sync Across TVs",
                subtitle = "Sync Continue Watching, Favorites, IPTV Pins, and App Password via avp_sync.json",
                checked = settings.syncEnabled,
                onClick = { onSetSyncEnabled(!settings.syncEnabled) }
            )
        }

        item {
            val serverLabel = when {
                smbServers.isEmpty() -> "No SMB Server"
                settings.syncServerId < 0L -> "Auto (${activeSyncServer?.name ?: "READYSHARE"})"
                else -> activeSyncServer?.name ?: "Auto"
            }
            SettingCycleRow(
                title = "Sync SMB Server",
                subtitle = "Router or NAS share where avp_sync.json is stored",
                value = serverLabel,
                onClick = {
                    val savedIds = listOf(-1L) + smbServers.mapNotNull { it.id.takeIf { id -> id > 0L } }
                    if (savedIds.size > 1) {
                        val curIdx = savedIds.indexOf(settings.syncServerId).coerceAtLeast(0)
                        val nextId = savedIds[(curIdx + 1) % savedIds.size]
                        onSetSyncTarget(nextId, settings.syncFolderPath)
                    }
                }
            )
        }

        item {
            val folderDisplay = settings.syncFolderPath.ifBlank {
                if (activeSyncServer?.shareName?.isNotBlank() == true) "${activeSyncServer.shareName}/ (root)"
                else "Browse..."
            }
            SettingCycleRow(
                title = "Sync Folder",
                subtitle = "Browse your router or NAS share to pick where avp_sync.json is saved",
                value = folderDisplay,
                accent = AvpColors.Secondary,
                onClick = { showSyncFolderDialog = true }
            )
        }

        item {
            val statusSub = syncStatusText ?: if (settings.lastSyncMs > 0L) {
                val mins = ((System.currentTimeMillis() - settings.lastSyncMs) / 60_000L).coerceAtLeast(0L)
                if (mins == 0L) "Last synced just now" else "Last synced ${mins}m ago"
            } else {
                "Reads & merges avp_sync.json without overwriting other TVs"
            }
            SettingCycleRow(
                title = "Sync Now",
                subtitle = statusSub,
                value = if (isSyncing) "Syncing..." else "Sync Now",
                accent = AvpColors.Primary,
                onClick = { if (!isSyncing) onSyncNow() }
            )
        }

        // --- Remote Shortcut ---
        item { SectionHeader("REMOTE SHORTCUT") }

        item {
            val shortcutSub = if (accessibilityActive) {
                "Service active — pressing Netflix on your remote launches AVP"
            } else {
                "Enable 'AVP Remote Shortcut' in TV Accessibility Settings to activate"
            }
            SettingToggleRow(
                title = "Netflix Button Opens AVP",
                subtitle = shortcutSub,
                checked = settings.netflixButtonLaunchAvp,
                onClick = { onSetNetflixButtonLaunchAvp(!settings.netflixButtonLaunchAvp) }
            )
        }

        if (!accessibilityActive) {
            item {
                SettingCycleRow(
                    title = "Enable TV Accessibility Service",
                    subtitle = "Opens system Accessibility settings to turn on AVP Remote Shortcut",
                    value = "Open",
                    accent = AvpColors.Primary,
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                )
            }
        }

        // --- Security ---
        item { SectionHeader("SECURITY") }

        item {
            SettingToggleRow(
                title = "Password Protect App",
                subtitle = "Ask for your password every time AVP is launched",
                checked = settings.passwordProtectEnabled,
                onClick = {
                    if (!settings.passwordProtectEnabled && settings.appPassword.isBlank()) {
                        showPasswordDialog = true
                    } else {
                        onSetPasswordProtectEnabled(!settings.passwordProtectEnabled)
                    }
                }
            )
        }

        item {
            SettingCycleRow(
                title = "App Password",
                subtitle = "Password required on launch when protection is enabled",
                value = if (settings.appPassword.isNotBlank()) "••••••  (Edit)" else "Not Set",
                accent = if (settings.appPassword.isNotBlank()) AvpColors.Secondary else AvpColors.TextMuted,
                onClick = {
                    showPasswordDialog = true
                }
            )
        }

        // --- Maintenance ---
        item { SectionHeader("STORAGE & CACHE") }

        item {
            SettingCycleRow(
                title = "Clear Directory Cache",
                subtitle = "Force fresh listings from all network shares on next open",
                value = "Clear",
                accent = AvpColors.Primary,
                onClick = onClearCache
            )
        }

        item {
            SettingCycleRow(
                title = "Clear Watch History",
                subtitle = "Remove all saved resume positions and watched badges",
                value = "Clear",
                accent = AvpColors.Danger,
                onClick = onClearHistory
            )
        }
    }

    if (showPasswordDialog) {
        SetPasswordDialog(
            currentPassword = settings.appPassword,
            onDismiss = { showPasswordDialog = false },
            onSave = { newPassword ->
                onSetAppPassword(newPassword)
                showPasswordDialog = false
            }
        )
    }

    if (showSyncFolderDialog) {
        BrowseSyncFolderDialog(
            availableServers = smbServers,
            initialServer = activeSyncServer,
            initialPath = settings.syncFolderPath,
            onBrowseFolders = onBrowseSyncFolders,
            onDismiss = { showSyncFolderDialog = false },
            onSelect = { server, path ->
                onSelectSyncFolder(server, path)
                showSyncFolderDialog = false
            }
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun BrowseSyncFolderDialog(
    availableServers: List<NetworkServer>,
    initialServer: NetworkServer?,
    initialPath: String,
    onBrowseFolders: suspend (NetworkServer, String, String?) -> Result<List<NetworkFileItem>>,
    onDismiss: () -> Unit,
    onSelect: (NetworkServer, String) -> Unit
) {
    var selectedServer by remember { mutableStateOf(initialServer) }
    var currentPath by remember { mutableStateOf(initialPath.trim().trim('/', '\\')) }
    var currentDirectUri by remember { mutableStateOf<String?>(null) }
    var folders by remember { mutableStateOf<List<NetworkFileItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedServer, currentPath, currentDirectUri) {
        val srv = selectedServer ?: return@LaunchedEffect
        isLoading = true
        errorMsg = null
        val res = onBrowseFolders(srv, currentPath, currentDirectUri)
        isLoading = false
        res.onSuccess { list ->
            folders = list
        }.onFailure { err ->
            folders = emptyList()
            errorMsg = err.message ?: "Unable to list folders"
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(560.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val srv = selectedServer
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (srv == null) "Select SMB Server" else "Browse Sync Folder",
                        style = MaterialTheme.typography.headlineSmall,
                        color = AvpColors.TextPrimary
                    )
                    if (srv != null) {
                        val pathDisplay = buildString {
                            append(srv.name)
                            if (srv.shareName.isNotBlank()) append(" / ${srv.shareName}")
                            if (currentPath.isNotBlank()) append(" / ${currentPath.replace("/", " / ")}")
                        }
                        Text(
                            text = pathDisplay,
                            style = MaterialTheme.typography.bodySmall,
                            color = AvpColors.Secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (srv != null && availableServers.size > 1) {
                    Surface(
                        onClick = {
                            selectedServer = null
                            currentPath = ""
                            currentDirectUri = null
                        },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = AvpColors.Surface,
                            focusedContainerColor = AvpColors.Primary,
                            contentColor = AvpColors.TextSecondary,
                            focusedContentColor = Color.White
                        )
                    ) {
                        Text(
                            text = "Switch Server",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            if (srv == null) {
                if (availableServers.isEmpty()) {
                    Text(
                        text = "No SMB servers found yet. Visit the Network tab first so AVP discovers your router share.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AvpColors.TextSecondary
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.heightIn(max = 280.dp)
                    ) {
                        items(availableServers, key = { "${it.id}_${it.host}_${it.shareName}" }) { server ->
                            Surface(
                                onClick = {
                                    selectedServer = server
                                    currentPath = ""
                                    currentDirectUri = null
                                },
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = AvpColors.Surface,
                                    focusedContainerColor = AvpColors.Primary,
                                    contentColor = AvpColors.TextPrimary,
                                    focusedContentColor = Color.White
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(server.name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = if (server.shareName.isNotBlank()) "//${server.host}/${server.shareName}" else "//${server.host}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = AvpColors.TextSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                val canSelectCurrent = srv.shareName.isNotBlank() || currentPath.isNotBlank()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (currentPath.isNotBlank()) {
                        Surface(
                            onClick = {
                                val parent = currentPath.substringBeforeLast('/', "")
                                currentPath = parent
                                currentDirectUri = null
                            },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = AvpColors.Surface,
                                focusedContainerColor = AvpColors.Primary,
                                contentColor = AvpColors.TextPrimary,
                                focusedContentColor = Color.White
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text("Up", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    if (canSelectCurrent) {
                        Surface(
                            onClick = { onSelect(srv, currentPath) },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = AvpColors.Primary,
                                focusedContainerColor = AvpColors.PrimaryGlow,
                                contentColor = Color.White,
                                focusedContentColor = Color.White
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Select This Folder", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    } else {
                        Text(
                            text = "Open a share below, then select a folder",
                            style = MaterialTheme.typography.bodySmall,
                            color = AvpColors.TextSecondary,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 260.dp)
                ) {
                    when {
                        isLoading -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = AvpColors.Primary, strokeWidth = 3.dp)
                            }
                        }
                        errorMsg != null -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(errorMsg!!, style = MaterialTheme.typography.bodyMedium, color = AvpColors.Danger)
                            }
                        }
                        folders.isEmpty() -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "No subfolders here — click \"Select This Folder\" above to use this folder.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AvpColors.TextSecondary
                                )
                            }
                        }
                        else -> {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(folders, key = { it.id }) { folder ->
                                    Surface(
                                        onClick = {
                                            currentPath = folder.path.trim('/')
                                            currentDirectUri = folder.fullUri
                                        },
                                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                                        colors = ClickableSurfaceDefaults.colors(
                                            containerColor = AvpColors.Surface,
                                            focusedContainerColor = AvpColors.Primary,
                                            contentColor = AvpColors.TextPrimary,
                                            focusedContentColor = Color.White
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Folder,
                                                contentDescription = null,
                                                tint = AvpColors.Primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Text(
                                                text = folder.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Surface(
                    onClick = onDismiss,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.Surface,
                        focusedContainerColor = AvpColors.Primary,
                        contentColor = AvpColors.TextPrimary,
                        focusedContentColor = Color.White
                    )
                ) {
                    Text("Cancel", modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SetPasswordDialog(
    currentPassword: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var password by remember { mutableStateOf(currentPassword) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(440.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Set App Password",
                style = MaterialTheme.typography.headlineMedium,
                color = AvpColors.TextPrimary
            )
            Text(
                text = "Enter the password that AVP will ask for on launch.",
                style = MaterialTheme.typography.bodyMedium,
                color = AvpColors.TextSecondary
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AvpColors.Primary,
                    unfocusedBorderColor = AvpColors.Divider,
                    focusedTextColor = AvpColors.TextPrimary,
                    unfocusedTextColor = AvpColors.TextPrimary,
                    focusedLabelColor = AvpColors.Primary,
                    unfocusedLabelColor = AvpColors.TextSecondary,
                    cursorColor = AvpColors.Primary
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Surface(
                    onClick = onDismiss,
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.Surface,
                        focusedContainerColor = AvpColors.Primary,
                        contentColor = AvpColors.TextPrimary,
                        focusedContentColor = Color.White
                    )
                ) {
                    Text("Cancel", modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
                Spacer(Modifier.width(10.dp))
                Surface(
                    onClick = { onSave(password) },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AvpColors.Primary,
                        focusedContainerColor = AvpColors.PrimaryGlow,
                        contentColor = Color(0xFF061124),
                        focusedContentColor = Color.White
                    )
                ) {
                    Text("Save", modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = AvpColors.TextMuted,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SettingCycleRow(
    title: String,
    subtitle: String,
    value: String,
    accent: Color = AvpColors.Secondary,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.012f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AvpColors.Surface,
            focusedContainerColor = AvpColors.SurfaceFocused,
            contentColor = AvpColors.TextPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, AvpColors.Primary))
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = accent,
                modifier = Modifier.padding(start = 16.dp)
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onClick: () -> Unit
) {
    SettingCycleRow(
        title = title,
        subtitle = subtitle,
        value = if (checked) "ON" else "OFF",
        accent = if (checked) AvpColors.Secondary else AvpColors.TextMuted,
        onClick = onClick
    )
}
