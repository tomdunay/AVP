package com.avp.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayCircleFilled
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.avp.tv.player.PlayerScreen
import com.avp.tv.ui.* // MainViewModel, NavSection and the MainViewModel feature extensions
import com.avp.tv.ui.browser.FileBrowserScreen
import com.avp.tv.ui.favorites.FavoritesScreen
import com.avp.tv.ui.iptv.IptvScreen
import com.avp.tv.ui.network.NetworkScreen
import com.avp.tv.ui.recent.ContinueWatchingScreen
import com.avp.tv.ui.settings.SettingsScreen
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.AvpTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AvpTheme {
                AvpRootApp(viewModel = viewModel)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.lockAppIfProtected()
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AvpRootApp(viewModel: MainViewModel) {
    val selectedSection by viewModel.selectedSection.collectAsState()
    val servers by viewModel.servers.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val favoriteUris by viewModel.favoriteUris.collectAsState()
    val watchHistory by viewModel.watchHistory.collectAsState()
    val watchHistoryMap by viewModel.watchHistoryMap.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val settingsLoaded by viewModel.settingsLoaded.collectAsState()
    val isAppUnlocked by viewModel.isAppUnlocked.collectAsState()
    val discoveredDevices by viewModel.discoveredDevices.collectAsState()
    val isScanningLan by viewModel.isScanningLan.collectAsState()
    val browserState by viewModel.browserState.collectAsState()
    val iptvState by viewModel.iptvState.collectAsState()
    val playbackSession by viewModel.playbackSession.collectAsState()
    val toastMessage by viewModel.toastMessage.collectAsState()
    val isSyncing by viewModel.isSyncing.collectAsState()
    val syncStatusText by viewModel.syncStatusText.collectAsState()

    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(2600)
            viewModel.clearToast()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AvpColors.AmbientBackdrop)
    ) {
        if (!settingsLoaded) {
            // Brief blank obsidian backdrop while DataStore loads lock state (<15ms)
        } else if (settings.passwordProtectEnabled && settings.appPassword.isNotBlank() && !isAppUnlocked) {
            PasswordLockScreen(
                onUnlockAttempt = viewModel::tryUnlockApp
            )
        } else if (playbackSession != null) {
            PlayerScreen(
                session = playbackSession!!,
                settings = settings,
                onSaveProgress = viewModel::saveWatchProgress,
                onPlayNext = viewModel::playNextInPlaylist,
                onPlayPrevious = viewModel::playPreviousInPlaylist,
                onJumpToLastChannel = viewModel::jumpToLastChannel,
                onReportDeadIptvChannel = viewModel::reportDeadIptvChannel,
                onSetSharpening = viewModel::setSharpeningLevel,
                onSetDebanding = viewModel::setDebandingEnabled,
                onSetColorPreset = viewModel::setColorPreset,
                onSetDeinterlace = viewModel::setDeinterlaceMode,
                onSetAutoFrameRate = viewModel::setAutoFrameRateMatch,
                onResetEnhancements = viewModel::resetEnhancements,
                onExit = viewModel::closePlayer
            )
        } else {
            Row(modifier = Modifier.fillMaxSize()) {
                // Sleek Left Navigation Rail
                AvpNavRail(
                    selected = selectedSection,
                    onSelect = viewModel::selectSection
                )

                // Vertical hairline divider
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(AvpColors.Divider)
                )

                // Active Content Pane with snappy 120ms crossfade
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    val activePaneKey = if (browserState.server != null) "BROWSER" else selectedSection.name
                    Crossfade(
                        targetState = activePaneKey,
                        animationSpec = tween(durationMillis = 120),
                        label = "paneTransition"
                    ) { pane ->
                        if (pane == "BROWSER" && browserState.server != null) {
                            FileBrowserScreen(
                                state = browserState,
                                favoriteUris = favoriteUris,
                                watchHistoryMap = watchHistoryMap,
                                showAlphabetOverlay = settings.showAlphabetOverlay,
                                onNavigateUp = { viewModel.navigateUp() },
                                onNavigateToBreadcrumb = viewModel::navigateToBreadcrumb,
                                onOpenDirectory = viewModel::openDirectory,
                                onPlayVideo = viewModel::playVideoFromBrowser,
                                onTogglePinCurrentFolder = viewModel::togglePinCurrentFolder,
                                onToggleFavoriteItem = viewModel::toggleFavoriteItem,
                                onMarkWatched = viewModel::markItemWatched,
                                onDeleteItem = viewModel::deleteNetworkItem,
                                onCycleSortOrder = viewModel::cycleSortOrder,
                                onToggleViewMode = viewModel::toggleViewMode,
                                onRefresh = viewModel::refreshCurrentDirectory,
                                onSearchQueryChange = viewModel::updateSearchQuery
                            )
                        } else {
                            when (selectedSection) {
                                NavSection.FAVORITES -> FavoritesScreen(
                                    favorites = favorites,
                                    onOpenFavorite = viewModel::openFavorite,
                                    onRenameFavorite = viewModel::renameFavorite,
                                    onRemoveFavorite = viewModel::removeFavorite
                                )

                                NavSection.NETWORK -> NetworkScreen(
                                    servers = servers,
                                    discoveredDevices = discoveredDevices,
                                    isScanning = isScanningLan,
                                    onOpenServer = { viewModel.openServer(it) },
                                    onOpenDiscoveredDevice = viewModel::openDiscoveredDevice,
                                    onSaveServer = { viewModel.saveServer(it) },
                                    onDeleteServer = viewModel::deleteServer,
                                    onTestConnection = viewModel::testServerConnection,
                                    onStartScan = viewModel::startLanDiscovery,
                                    onPlayDirectUrl = viewModel::playDirectUrl
                                )

                                NavSection.RECENT -> ContinueWatchingScreen(
                                    history = watchHistory,
                                    onResume = viewModel::playFromHistory,
                                    onOpenFolder = viewModel::openFolderFromHistory,
                                    onDeleteItem = viewModel::deleteFromHistory,
                                    onClearHistory = viewModel::clearWatchHistory
                                )

                                NavSection.IPTV -> IptvScreen(
                                    state = iptvState,
                                    favoriteUris = favoriteUris,
                                    pinnedCountries = settings.pinnedIptvCountries,
                                    pinnedChannels = settings.pinnedIptvChannels,
                                    hiddenChannels = settings.hiddenIptvChannels,
                                    channelGridView = settings.iptvChannelGridView,
                                    onToggleChannelGridView = { viewModel.setIptvChannelGridView(!settings.iptvChannelGridView) },
                                    onSelectCountry = viewModel::selectIptvCountry,
                                    onPlayChannel = viewModel::playIptvChannel,
                                    onToggleFavoriteChannel = viewModel::toggleFavoriteIptvChannel,
                                    onToggleFavoriteCountry = viewModel::toggleFavoriteIptvCountry,
                                    onTogglePinCountryToTop = viewModel::togglePinIptvCountryToTop,
                                    onTogglePinChannelToTop = viewModel::togglePinIptvChannelToTop,
                                    onToggleHideChannel = viewModel::toggleHideIptvChannel,
                                    onToggleShowHiddenChannels = viewModel::toggleShowHiddenIptvChannels,
                                    onUnhideAllChannels = viewModel::unhideAllIptvChannels,
                                    onCheckCountryStreams = viewModel::checkActiveCountryStreams,
                                    onHideOfflineChannels = viewModel::hideOfflineChannelsInActiveCountry,
                                    onSelectCategory = viewModel::selectIptvCategory,
                                    onUpdateSearch = viewModel::updateIptvSearch,
                                    onRefresh = { viewModel.loadIptv(forceRefresh = true) },
                                    onAddCustomM3uUrl = viewModel::addCustomIptvUrl
                                )

                                NavSection.SETTINGS -> SettingsScreen(
                                    settings = settings,
                                    servers = servers,
                                    discoveredDevices = discoveredDevices,
                                    isSyncing = isSyncing,
                                    syncStatusText = syncStatusText,
                                    onBrowseSyncFolders = viewModel::browseSyncSubfolders,
                                    onSelectSyncFolder = viewModel::selectSyncFolder,
                                    onSetHwDecoding = viewModel::setHwDecodingMode,
                                    onSetNetworkCache = viewModel::setNetworkCacheMs,
                                    onSetIptvBuffer = viewModel::setIptvBufferMs,
                                    onSetAudioPassthrough = viewModel::setAudioPassthrough,
                                    onSetSkipInterval = viewModel::setSkipIntervalSeconds,
                                    onSetResumeMode = viewModel::setResumeMode,
                                    onSetAutoPlayNext = viewModel::setAutoPlayNext,
                                    onSetDefaultViewMode = viewModel::setDefaultViewMode,
                                    onSetDefaultSortOrder = viewModel::setDefaultSortOrder,
                                    onSetShowHiddenFiles = viewModel::setShowHiddenFiles,
                                    onSetShowAlphabetOverlay = viewModel::setShowAlphabetOverlay,
                                    onSetPasswordProtectEnabled = viewModel::setPasswordProtectEnabled,
                                    onSetAppPassword = viewModel::setAppPassword,
                                    onSetSyncEnabled = viewModel::setSyncEnabled,
                                    onSetSyncTarget = viewModel::setSyncTarget,
                                    onSyncNow = { viewModel.syncNow(silent = false) },
                                    onSetNetflixButtonLaunchAvp = viewModel::setNetflixButtonLaunchAvp,
                                    onClearCache = viewModel::clearDirectoryCache,
                                    onClearHistory = viewModel::clearWatchHistory
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sleek floating toast notification
        AnimatedVisibility(
            visible = toastMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(28.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(AvpColors.SurfaceElevated)
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(
                    text = toastMessage ?: "",
                    style = MaterialTheme.typography.titleMedium,
                    color = AvpColors.TextPrimary
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PasswordLockScreen(
    onUnlockAttempt: (String) -> Boolean
) {
    var password by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AvpColors.AmbientBackdrop),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .width(420.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(AvpColors.SurfaceElevated)
                .border(1.dp, AvpColors.Divider, RoundedCornerShape(22.dp))
                .padding(32.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(AvpColors.Primary.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = AvpColors.Primary,
                    modifier = Modifier.size(28.dp)
                )
            }

            Text(
                text = "AVP Locked",
                style = MaterialTheme.typography.headlineMedium,
                color = AvpColors.TextPrimary
            )
            Text(
                text = "Enter your password to continue",
                style = MaterialTheme.typography.bodyMedium,
                color = AvpColors.TextSecondary
            )

            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    showError = false
                },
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

            if (showError) {
                Text(
                    text = "Incorrect password. Please try again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AvpColors.Danger
                )
            }

            Surface(
                onClick = {
                    if (!onUnlockAttempt(password)) {
                        showError = true
                        password = ""
                    }
                },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.Primary,
                    focusedContainerColor = AvpColors.PrimaryGlow,
                    contentColor = Color(0xFF061124),
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(modifier = Modifier.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                    Text("Unlock", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AvpNavRail(
    selected: NavSection,
    onSelect: (NavSection) -> Unit
) {
    var railHasFocus by remember { mutableStateOf(false) }
    val railAlpha by animateFloatAsState(
        targetValue = if (railHasFocus) 1f else 0.84f,
        animationSpec = tween(160),
        label = "railAlpha"
    )

    Column(
        modifier = Modifier
            .width(178.dp)
            .fillMaxHeight()
            .background(AvpColors.SurfaceGlass)
            .onFocusChanged { railHasFocus = it.hasFocus }
            .alpha(railAlpha)
            .padding(horizontal = 14.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Brand Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayCircleFilled,
                contentDescription = null,
                tint = AvpColors.Primary,
                modifier = Modifier.size(30.dp)
            )
            Column {
                Text(
                    text = "AVP",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AvpColors.TextPrimary,
                    letterSpacing = 1.sp
                )
                Text(
                    text = "VLC Network TV",
                    fontSize = 10.sp,
                    color = AvpColors.Secondary
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        NavRailItem(
            icon = Icons.Rounded.Star,
            label = NavSection.FAVORITES.label,
            selected = selected == NavSection.FAVORITES,
            accent = AvpColors.FavoriteGold,
            onClick = { onSelect(NavSection.FAVORITES) }
        )
        NavRailItem(
            icon = Icons.Rounded.Lan,
            label = NavSection.NETWORK.label,
            selected = selected == NavSection.NETWORK,
            accent = AvpColors.Primary,
            onClick = { onSelect(NavSection.NETWORK) }
        )
        NavRailItem(
            icon = Icons.Rounded.History,
            label = NavSection.RECENT.label,
            selected = selected == NavSection.RECENT,
            accent = AvpColors.Secondary,
            onClick = { onSelect(NavSection.RECENT) }
        )
        NavRailItem(
            icon = Icons.Rounded.LiveTv,
            label = NavSection.IPTV.label,
            selected = selected == NavSection.IPTV,
            accent = Color(0xFF9B7BFF),
            onClick = { onSelect(NavSection.IPTV) }
        )

        Spacer(Modifier.weight(1f))

        NavRailItem(
            icon = Icons.Rounded.Settings,
            label = NavSection.SETTINGS.label,
            selected = selected == NavSection.SETTINGS,
            accent = AvpColors.TextSecondary,
            onClick = { onSelect(NavSection.SETTINGS) }
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun NavRailItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) AvpColors.SurfaceElevated else Color.Transparent,
            focusedContainerColor = AvpColors.SurfaceFocused,
            contentColor = if (selected) Color.White else AvpColors.TextSecondary,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, AvpColors.Primary))
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(20.dp)
                    .clip(CircleShape)
                    .background(if (selected) accent else Color.Transparent)
            )
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) accent else AvpColors.TextSecondary,
                modifier = Modifier.size(21.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}
