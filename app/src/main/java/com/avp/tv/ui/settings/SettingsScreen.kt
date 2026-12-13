package com.avp.tv.ui.settings

import com.avp.tv.i18n.str
import com.avp.tv.i18n.AppLanguage
import com.avp.tv.R
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import com.avp.tv.data.share.ShareSupport
import com.avp.tv.ui.NavSection
import com.avp.tv.ui.share.ShareAvpDialog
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
    onSetAutoLowerBitrate: (Boolean) -> Unit,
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
    var showPasswordDialog by remember { mutableStateOf(false) }
    var showSyncFolderDialog by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val canShareAvp = remember(context) { ShareSupport.isAvailable(context) }
    val smbServers = remember(servers, discoveredDevices) {
        val saved = servers.filter { it.protocol == NetworkProtocol.SMB }
        val savedHosts = saved.map { it.host.lowercase() }.toSet()
        val discovered = discoveredDevices
            .filter { it.protocol == NetworkProtocol.SMB && it.host.lowercase() !in savedHosts }
            .distinctBy { "${it.host.lowercase()}:${it.port}" }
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
            Text(str(R.string.settings_title), style = MaterialTheme.typography.displaySmall, color = AvpColors.TextPrimary)
            Text(
                str(R.string.settings_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = AvpColors.TextSecondary
            )
            Spacer(Modifier.height(10.dp))
        }

        // --- Language (first, so it's easy to find even in a language you can't read) ---
        item { SectionHeader(str(R.string.section_language)) }
        item {
            val currentTag = remember(context) { AppLanguage.currentTag(context) }
            val current = AppLanguage.options.firstOrNull { it.tag == currentTag }
            val title = str(R.string.language)
            SettingCycleRow(
                // Always include the English word so the row can be found after picking the wrong language
                title = if (title == "Language") title else "$title (Language)",
                subtitle = str(R.string.language_sub),
                value = current?.nativeName?.ifBlank { null } ?: str(R.string.language_system_default),
                accent = AvpColors.Secondary,
                onClick = { showLanguageDialog = true }
            )
        }

        // --- Startup Screen ---
        item { SectionHeader(str(R.string.section_startup)) }

        item {
            SettingToggleRow(
                title = str(R.string.custom_start_screen),
                subtitle = str(R.string.custom_start_screen_sub),
                checked = settings.customStartScreenEnabled,
                onClick = { onSetCustomStartScreenEnabled(!settings.customStartScreenEnabled) }
            )
        }

        if (settings.customStartScreenEnabled) {
            item {
                val activeStart = NavSection.entries.firstOrNull { it.name == settings.customStartScreen }
                    ?: NavSection.NETWORK
                SettingCycleRow(
                    title = str(R.string.start_screen),
                    subtitle = str(R.string.start_screen_sub),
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
        item { SectionHeader(str(R.string.section_vlc_engine)) }

        item {
            SettingCycleRow(
                title = str(R.string.hw_acceleration),
                subtitle = str(R.string.hw_acceleration_sub),
                value = settings.hwDecodingMode.label,
                onClick = {
                    val next = HwDecodingMode.entries[(settings.hwDecodingMode.ordinal + 1) % HwDecodingMode.entries.size]
                    onSetHwDecoding(next)
                }
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.lan_buffer),
                subtitle = str(R.string.lan_buffer_sub),
                value = str(R.string.value_ms, settings.networkCacheMs),
                onClick = {
                    val curIdx = CACHE_OPTIONS.indexOf(settings.networkCacheMs).let { if (it < 0) 2 else it }
                    onSetNetworkCache(CACHE_OPTIONS[(curIdx + 1) % CACHE_OPTIONS.size])
                }
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.iptv_buffer),
                subtitle = str(R.string.iptv_buffer_sub),
                value = str(R.string.value_ms, settings.iptvBufferMs),
                onClick = {
                    val curIdx = IPTV_BUFFER_OPTIONS.indexOf(settings.iptvBufferMs).let { if (it < 0) 2 else it }
                    onSetIptvBuffer(IPTV_BUFFER_OPTIONS[(curIdx + 1) % IPTV_BUFFER_OPTIONS.size])
                }
            )
        }

        item {
            SettingToggleRow(
                title = str(R.string.auto_lower_bitrate),
                subtitle = str(R.string.auto_lower_bitrate_sub),
                checked = settings.autoLowerBitrate,
                onClick = { onSetAutoLowerBitrate(!settings.autoLowerBitrate) }
            )
        }

        item {
            SettingToggleRow(
                title = str(R.string.hdmi_passthrough),
                subtitle = str(R.string.hdmi_passthrough_sub),
                checked = settings.audioPassthrough,
                onClick = { onSetAudioPassthrough(!settings.audioPassthrough) }
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.skip_interval),
                subtitle = str(R.string.skip_interval_sub),
                value = str(R.string.value_seconds_short, settings.skipIntervalSeconds),
                onClick = {
                    val curIdx = SKIP_OPTIONS.indexOf(settings.skipIntervalSeconds).let { if (it < 0) 1 else it }
                    onSetSkipInterval(SKIP_OPTIONS[(curIdx + 1) % SKIP_OPTIONS.size])
                }
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.resume_behavior),
                subtitle = str(R.string.resume_behavior_sub),
                value = settings.resumeMode.label,
                onClick = {
                    val next = ResumeMode.entries[(settings.resumeMode.ordinal + 1) % ResumeMode.entries.size]
                    onSetResumeMode(next)
                }
            )
        }

        item {
            SettingToggleRow(
                title = str(R.string.autoplay_next),
                subtitle = str(R.string.autoplay_next_sub),
                checked = settings.autoPlayNext,
                onClick = { onSetAutoPlayNext(!settings.autoPlayNext) }
            )
        }

        // --- Video Enhancements ---
        item { SectionHeader(str(R.string.section_video_enhancements)) }

        item {
            SettingCycleRow(
                title = str(R.string.sharpening),
                subtitle = str(R.string.sharpening_sub),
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
                title = str(R.string.cinema_audio),
                subtitle = str(R.string.cinema_audio_sub),
                checked = settings.debandingEnabled,
                onClick = { onSetDebanding(!settings.debandingEnabled) }
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.color_preset),
                subtitle = str(R.string.color_preset_sub),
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
                title = str(R.string.deinterlace_mode),
                subtitle = str(R.string.deinterlace_mode_sub),
                value = settings.deinterlaceMode.label,
                onClick = {
                    val next = DeinterlaceMode.entries[(settings.deinterlaceMode.ordinal + 1) % DeinterlaceMode.entries.size]
                    onSetDeinterlace(next)
                }
            )
        }

        item {
            SettingToggleRow(
                title = str(R.string.auto_frame_rate),
                subtitle = str(R.string.auto_frame_rate_sub),
                checked = settings.autoFrameRateMatch,
                onClick = { onSetAutoFrameRate(!settings.autoFrameRateMatch) }
            )
        }

        if (settings.activeEnhancementCount > 0) {
            item {
                SettingCycleRow(
                    title = str(R.string.reset_video_enhancements),
                    subtitle = str(R.string.reset_video_enhancements_sub),
                    value = str(R.string.action_reset),
                    accent = AvpColors.Danger,
                    onClick = onResetEnhancements
                )
            }
        }

        // --- Navigation & UI ---
        item { SectionHeader(str(R.string.section_file_browser)) }

        item {
            SettingCycleRow(
                title = str(R.string.default_view_mode),
                subtitle = str(R.string.default_view_mode_sub),
                value = settings.defaultViewMode.label,
                onClick = {
                    val next = if (settings.defaultViewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
                    onSetDefaultViewMode(next)
                }
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.default_sort_order),
                subtitle = str(R.string.default_sort_order_sub),
                value = settings.defaultSortOrder.label,
                onClick = {
                    val next = SortOrder.entries[(settings.defaultSortOrder.ordinal + 1) % SortOrder.entries.size]
                    onSetDefaultSortOrder(next)
                }
            )
        }

        item {
            SettingToggleRow(
                title = str(R.string.fast_scroll_overlay),
                subtitle = str(R.string.fast_scroll_overlay_sub),
                checked = settings.showAlphabetOverlay,
                onClick = { onSetShowAlphabetOverlay(!settings.showAlphabetOverlay) }
            )
        }

        item {
            SettingToggleRow(
                title = str(R.string.show_hidden_files),
                subtitle = str(R.string.show_hidden_files_sub),
                checked = settings.showHiddenFiles,
                onClick = { onSetShowHiddenFiles(!settings.showHiddenFiles) }
            )
        }

        // --- Multi-TV Household Sync ---
        item { SectionHeader(str(R.string.section_sync)) }

        item {
            SettingToggleRow(
                title = str(R.string.auto_sync),
                subtitle = str(R.string.auto_sync_sub),
                checked = settings.syncEnabled,
                onClick = { onSetSyncEnabled(!settings.syncEnabled) }
            )
        }

        item {
            val serverLabel = when {
                smbServers.isEmpty() -> str(R.string.no_smb_server)
                settings.syncServerId < 0L -> str(R.string.sync_server_auto, activeSyncServer?.name ?: "READYSHARE")
                else -> activeSyncServer?.name ?: str(R.string.auto)
            }
            SettingCycleRow(
                title = str(R.string.sync_smb_server),
                subtitle = str(R.string.sync_smb_server_sub),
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
                if (activeSyncServer?.shareName?.isNotBlank() == true) str(R.string.share_root, activeSyncServer.shareName)
                else str(R.string.browse_ellipsis)
            }
            SettingCycleRow(
                title = str(R.string.sync_folder),
                subtitle = str(R.string.sync_folder_sub),
                value = folderDisplay,
                accent = AvpColors.Secondary,
                onClick = { showSyncFolderDialog = true }
            )
        }

        item {
            val statusSub = syncStatusText ?: if (settings.lastSyncMs > 0L) {
                val mins = ((System.currentTimeMillis() - settings.lastSyncMs) / 60_000L).coerceAtLeast(0L)
                if (mins == 0L) str(R.string.last_synced_now) else str(R.string.last_synced_mins, mins)
            } else {
                str(R.string.sync_now_sub)
            }
            SettingCycleRow(
                title = str(R.string.sync_now),
                subtitle = statusSub,
                value = if (isSyncing) str(R.string.syncing) else str(R.string.sync_now),
                accent = AvpColors.Primary,
                onClick = { if (!isSyncing) onSyncNow() }
            )
        }

        // --- Share AVP (phones and tablets only) ---
        if (canShareAvp) {
            item { SectionHeader(str(R.string.section_share)) }

            item {
                SettingCycleRow(
                    title = str(R.string.share_avp),
                    subtitle = str(R.string.share_avp_sub),
                    value = str(R.string.action_open),
                    accent = AvpColors.Primary,
                    onClick = { showShareDialog = true }
                )
            }
        }

        // --- Security ---
        item { SectionHeader(str(R.string.section_security)) }

        item {
            SettingToggleRow(
                title = str(R.string.password_protect),
                subtitle = str(R.string.password_protect_sub),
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
                title = str(R.string.app_password),
                subtitle = str(R.string.app_password_sub),
                value = if (settings.appPassword.isNotBlank()) str(R.string.password_set_edit) else str(R.string.not_set),
                accent = if (settings.appPassword.isNotBlank()) AvpColors.Secondary else AvpColors.TextMuted,
                onClick = {
                    showPasswordDialog = true
                }
            )
        }

        // --- Maintenance ---
        item { SectionHeader(str(R.string.section_storage)) }

        item {
            SettingCycleRow(
                title = str(R.string.clear_dir_cache),
                subtitle = str(R.string.clear_dir_cache_sub),
                value = str(R.string.action_clear),
                accent = AvpColors.Primary,
                onClick = onClearCache
            )
        }

        item {
            SettingCycleRow(
                title = str(R.string.clear_watch_history),
                subtitle = str(R.string.clear_watch_history_sub),
                value = str(R.string.action_clear),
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

    if (showShareDialog) {
        ShareAvpDialog(onDismiss = { showShareDialog = false })
    }

    if (showLanguageDialog) {
        LanguageDialog(
            currentTag = AppLanguage.currentTag(context),
            onDismiss = { showLanguageDialog = false },
            onSelect = { tag ->
                showLanguageDialog = false
                context.findActivity()?.let { AppLanguage.set(it, tag) }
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
            errorMsg = err.message ?: str(R.string.unable_list_folders)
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
                        text = if (srv == null) str(R.string.select_smb_server) else str(R.string.browse_sync_folder),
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
                            text = str(R.string.switch_server),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            if (srv == null) {
                if (availableServers.isEmpty()) {
                    Text(
                        text = str(R.string.no_smb_servers_found),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AvpColors.TextSecondary
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.heightIn(max = 280.dp)
                    ) {
                        items(availableServers, key = { "${it.id}_${it.host.lowercase()}_${it.port}_${it.shareName}" }) { server ->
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
                                Text(str(R.string.action_up), style = MaterialTheme.typography.labelLarge)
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
                                Text(str(R.string.select_this_folder), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    } else {
                        Text(
                            text = str(R.string.open_share_then_select),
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
                                    text = str(R.string.no_subfolders_here),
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
                    Text(str(R.string.action_cancel), modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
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
                text = str(R.string.set_app_password),
                style = MaterialTheme.typography.headlineMedium,
                color = AvpColors.TextPrimary
            )
            Text(
                text = str(R.string.set_app_password_sub),
                style = MaterialTheme.typography.bodyMedium,
                color = AvpColors.TextSecondary
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(str(R.string.password)) },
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
                    Text(str(R.string.action_cancel), modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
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
                    Text(str(R.string.action_save), modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
                }
            }
        }
    }
}

private fun android.content.Context.findActivity(): android.app.Activity? {
    var ctx: android.content.Context? = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun LanguageDialog(
    currentTag: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val initialFocus = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(50)
            runCatching { initialFocus.requestFocus() }
        }
        Column(
            modifier = Modifier
                .width(440.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = str(R.string.language),
                style = MaterialTheme.typography.headlineMedium,
                color = AvpColors.TextPrimary
            )
            Spacer(Modifier.height(4.dp))
            AppLanguage.options.forEach { option ->
                val selected = option.tag == currentTag
                val label = option.nativeName.ifBlank { str(R.string.language_system_default) }
                Surface(
                    onClick = { onSelect(option.tag) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (selected) Modifier.focusRequester(initialFocus) else Modifier),
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (selected) AvpColors.Surface else Color.Transparent,
                        focusedContainerColor = AvpColors.Primary,
                        contentColor = AvpColors.TextPrimary,
                        focusedContentColor = Color.White
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (selected) Text("✓", style = MaterialTheme.typography.titleMedium)
                    }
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
        value = if (checked) str(R.string.value_on) else str(R.string.value_off),
        accent = if (checked) AvpColors.Secondary else AvpColors.TextMuted,
        onClick = onClick
    )
}
