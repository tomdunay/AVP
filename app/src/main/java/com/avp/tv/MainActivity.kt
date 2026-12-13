package com.avp.tv

import com.avp.tv.i18n.str
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import com.avp.tv.data.iptv.IptvSource
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PlayCircleFilled
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.avp.tv.ui.theme.Surface
import androidx.tv.material3.Text
import com.avp.tv.player.PlayerScreen
import com.avp.tv.ui.MainViewModel
import com.avp.tv.ui.NavSection
import com.avp.tv.ui.browser.FileBrowserScreen
import com.avp.tv.ui.favorites.FavoritesScreen
import com.avp.tv.ui.iptv.IptvScreen
import com.avp.tv.ui.network.NetworkScreen
import com.avp.tv.ui.recent.ContinueWatchingScreen
import com.avp.tv.ui.settings.SettingsScreen
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.AvpTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun attachBaseContext(newBase: android.content.Context) {
        val localized = com.avp.tv.i18n.AppLanguage.wrap(newBase)
        com.avp.tv.i18n.Strings.init(localized)
        super.attachBaseContext(localized)
    }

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
        viewModel.stopLanDiscovery()
        viewModel.lockAppIfProtected()
    }
}

private enum class PipCorner {
    TOP_START, TOP_END, BOTTOM_START, BOTTOM_END
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
private fun AvpRootApp(viewModel: MainViewModel) {
    val selectedSection by viewModel.selectedSection.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val settingsLoaded by viewModel.settingsLoaded.collectAsState()
    val isAppUnlocked by viewModel.isAppUnlocked.collectAsState()
    val playbackSession by viewModel.playbackSession.collectAsState()
    val isPipMode by viewModel.isPipMode.collectAsState()
    val isBrowserOpen by remember(viewModel) {
        viewModel.browserState.map { it.server != null }.distinctUntilChanged()
    }.collectAsState(initial = false)
    val isIptvCountryOpen by remember(viewModel) {
        viewModel.iptvState.map { it.selectedCountry != null }.distinctUntilChanged()
    }.collectAsState(initial = false)
    val iptvSource by remember(viewModel) {
        viewModel.iptvState.map { it.source }.distinctUntilChanged()
    }.collectAsState(initial = IptvSource.COUNTRIES)

    val isNavRailHidden = settings.navRailHidden
    var isNavRailPeeking by remember { mutableStateOf(false) }
    var lastPeekDismissMs by remember { mutableLongStateOf(0L) }
    var bounceFocusToken by remember { mutableIntStateOf(0) }
    val navKeyTracker = remember {
        object {
            var lastLeftArrowMs = 0L
        }
    }
    val peekRailFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    fun dismissPeekRail() {
        if (isNavRailPeeking) {
            lastPeekDismissMs = System.currentTimeMillis()
            isNavRailPeeking = false
        }
    }

    fun canNavigateBackInMainApp(): Boolean {
        if (isNavRailHidden && isNavRailPeeking) return true
        if (isBrowserOpen) return true
        if (selectedSection == NavSection.IPTV && isIptvCountryOpen) return true
        return false
    }

    fun performBackInMainApp(): Boolean {
        if (isNavRailHidden && isNavRailPeeking) {
            dismissPeekRail()
            return true
        }
        if (viewModel.browserState.value.server != null) {
            return viewModel.navigateUp()
        }
        if (selectedSection == NavSection.IPTV && viewModel.iptvState.value.selectedCountry != null) {
            viewModel.selectIptvCountry(null, null)
            return true
        }
        return false
    }

    var pipCorner by remember { mutableStateOf(PipCorner.BOTTOM_END) }
    var pipDragX by remember { mutableFloatStateOf(0f) }
    var pipDragY by remember { mutableFloatStateOf(0f) }
    var isDraggingPip by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AvpColors.AmbientBackdrop)
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                val showingMain = playbackSession == null || isPipMode
                if (native.action == KeyEvent.ACTION_DOWN) {
                    if (native.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                        navKeyTracker.lastLeftArrowMs = System.currentTimeMillis()
                    }
                }
                if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                    val lockedNow = settingsLoaded && settings.passwordProtectEnabled &&
                        settings.appPassword.isNotBlank() && !isAppUnlocked
                    if (lockedNow) return@onPreviewKeyEvent false
                    if (isPipMode && playbackSession != null && native.keyCode == KeyEvent.KEYCODE_MENU) {
                        viewModel.exitPipMode()
                        return@onPreviewKeyEvent true
                    }
                    // Whenever the hidden left menu is peeking as an overlay, pressing Right
                    // ALWAYS dismisses it cleanly regardless of which screen or button has focus!
                    if (showingMain && isNavRailHidden && isNavRailPeeking &&
                        native.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                    ) {
                        dismissPeekRail()
                        return@onPreviewKeyEvent true
                    }
                }
                false
            }
    ) {
        if (!settingsLoaded) {
            // Brief blank obsidian backdrop while DataStore loads lock state (<15ms)
        } else {
            val isLocked = settings.passwordProtectEnabled && settings.appPassword.isNotBlank() && !isAppUnlocked
            val activeSession = playbackSession
            val showMainApp = !isLocked && (activeSession == null || isPipMode)

            LaunchedEffect(isNavRailHidden) {
                if (!isNavRailHidden) {
                    isNavRailPeeking = false
                } else {
                    lastPeekDismissMs = System.currentTimeMillis()
                }
            }

            LaunchedEffect(isNavRailPeeking) {
                if (isNavRailPeeking) {
                    delay(60)
                    runCatching { peekRailFocusRequester.requestFocus() }
                } else if (isNavRailHidden) {
                    delay(50)
                    runCatching { focusManager.moveFocus(FocusDirection.Right) }
                }
            }

            LaunchedEffect(bounceFocusToken) {
                if (bounceFocusToken > 0 && isNavRailHidden && !isNavRailPeeking) {
                    delay(16)
                    runCatching { focusManager.moveFocus(FocusDirection.Right) }
                }
            }

            // Authoritative root-level BackHandler (for Android gesture back & non-key Back dispatch):
            // Steps up one level in Network/IPTV or closes peeking menu; only exits the app at top level.
            BackHandler(enabled = showMainApp && canNavigateBackInMainApp()) {
                performBackInMainApp()
            }

            if (showMainApp) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        if (!isNavRailHidden) {
                            // Docked Left Navigation Rail (normal mode)
                            AvpNavRail(
                                selected = selectedSection,
                                isHidden = false,
                                pipTitle = if (isPipMode && activeSession != null) activeSession.currentItem.name else null,
                                onToggleHideRail = {
                                    lastPeekDismissMs = System.currentTimeMillis()
                                    isNavRailPeeking = false
                                    viewModel.setNavRailHidden(true)
                                },
                                onExpandPip = viewModel::exitPipMode,
                                onClosePip = viewModel::closePlayer,
                                iptvSource = iptvSource,
                                onSelectIptvSource = { src ->
                                    viewModel.selectIptvSource(src)
                                    viewModel.selectSection(NavSection.IPTV)
                                },
                                onSelect = viewModel::selectSection
                            )

                            // Vertical hairline divider
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(AvpColors.Divider)
                            )
                        } else if (!isNavRailPeeking) {
                            // Invisible 2dp left-edge focus catcher: ONLY reveals the hidden menu bar when
                            // the user explicitly pressed Left from the leftmost item (never on folder navigation/loading).
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .fillMaxHeight()
                                    .onFocusChanged { focusState ->
                                        if (focusState.isFocused) {
                                            val now = System.currentTimeMillis()
                                            val pressedLeftJustNow = (now - navKeyTracker.lastLeftArrowMs) < 250L
                                            if (pressedLeftJustNow && (now - lastPeekDismissMs) > 500L) {
                                                navKeyTracker.lastLeftArrowMs = 0L
                                                isNavRailPeeking = true
                                            } else {
                                                // Defer focus bounce to next frame — never call moveFocus() synchronously
                                                // inside onFocusChanged during AndroidComposeView.onEndApplyChanges()!
                                                bounceFocusToken++
                                            }
                                        }
                                    }
                                    .focusable()
                            )
                        }

                        // Active Content Pane (maximizes to 100% width when menu bar is hidden!)
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        val activePaneKey = if (isBrowserOpen) "BROWSER" else selectedSection.name
                        Crossfade(
                            targetState = activePaneKey,
                            animationSpec = tween(durationMillis = 120),
                            label = "paneTransition"
                        ) { pane ->
                            if (pane == "BROWSER") {
                                if (isBrowserOpen) {
                                    val browserState by viewModel.browserState.collectAsState()
                                    val favoriteUris by viewModel.favoriteUris.collectAsState()
                                    val watchHistoryMap by viewModel.watchHistoryMap.collectAsState()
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
                                }
                            } else {
                                val targetSection = NavSection.entries.firstOrNull { it.name == pane } ?: selectedSection
                                when (targetSection) {
                                    NavSection.FAVORITES -> {
                                        val favorites by viewModel.favorites.collectAsState()
                                        FavoritesScreen(
                                            favorites = favorites,
                                            onOpenFavorite = viewModel::openFavorite,
                                            onRenameFavorite = viewModel::renameFavorite,
                                            onRemoveFavorite = viewModel::removeFavorite
                                        )
                                    }

                                    NavSection.NETWORK -> {
                                        val servers by viewModel.servers.collectAsState()
                                        val discoveredDevices by viewModel.discoveredDevices.collectAsState()
                                        val isScanningLan by viewModel.isScanningLan.collectAsState()
                                        NetworkScreen(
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
                                    }

                                    NavSection.RECENT -> {
                                        val watchHistory by viewModel.watchHistory.collectAsState()
                                        ContinueWatchingScreen(
                                            history = watchHistory,
                                            onResume = viewModel::playFromHistory,
                                            onOpenFolder = viewModel::openFolderFromHistory,
                                            onRemoveItem = viewModel::removeFromHistory,
                                            onDeleteItem = viewModel::deleteFromHistory,
                                            onClearHistory = viewModel::clearWatchHistory
                                        )
                                    }

                                    NavSection.IPTV -> {
                                        val iptvState by viewModel.iptvState.collectAsState()
                                        val favoriteUris by viewModel.favoriteUris.collectAsState()
                                        IptvScreen(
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
                                    }

                                    NavSection.SETTINGS -> {
                                        val servers by viewModel.servers.collectAsState()
                                        val discoveredDevices by viewModel.discoveredDevices.collectAsState()
                                        val isSyncing by viewModel.isSyncing.collectAsState()
                                        val syncStatusText by viewModel.syncStatusText.collectAsState()
                                        SettingsScreen(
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
                                            onSetAutoLowerBitrate = viewModel::setAutoLowerBitrate,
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
                                            onSetCustomStartScreenEnabled = viewModel::setCustomStartScreenEnabled,
                                            onSetCustomStartScreen = viewModel::setCustomStartScreen,
                                            onSetSharpening = viewModel::setSharpeningLevel,
                                            onSetDebanding = viewModel::setDebandingEnabled,
                                            onSetColorPreset = viewModel::setColorPreset,
                                            onSetDeinterlace = viewModel::setDeinterlaceMode,
                                            onSetAutoFrameRate = viewModel::setAutoFrameRateMatch,
                                            onResetEnhancements = viewModel::resetEnhancements,
                                            onClearCache = viewModel::clearDirectoryCache,
                                            onClearHistory = viewModel::clearWatchHistory
                                        )
                                    }
                                }
                            }
                        }
                    }
                    }

                    // Subtle touch-only menu button when left nav rail is hidden (non-focusable so TV D-pad is unaffected)
                    if (isNavRailHidden && !isNavRailPeeking) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(start = 10.dp, top = 10.dp)
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AvpColors.SurfaceElevated.copy(alpha = 0.82f))
                                .border(1.dp, AvpColors.Divider, RoundedCornerShape(10.dp))
                                .pointerInput(Unit) {
                                    detectTapGestures { isNavRailPeeking = true }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Menu,
                                contentDescription = str(R.string.cd_open_menu),
                                tint = AvpColors.TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Tap-outside scrim to dismiss the overlaid menu on tablets (non-focusable so TV D-pad is unaffected)
                    AnimatedVisibility(
                        visible = isNavRailHidden && isNavRailPeeking,
                        enter = fadeIn(tween(140)),
                        exit = fadeOut(tween(140)),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.42f))
                                .pointerInput(Unit) {
                                    detectTapGestures { dismissPeekRail() }
                                }
                        )
                    }

                    // Sliding overlay Left Navigation Rail when hidden and user pressed Left to peek
                    AnimatedVisibility(
                        visible = isNavRailHidden && isNavRailPeeking,
                        enter = slideInHorizontally(initialOffsetX = { -it }) + fadeIn(tween(140)),
                        exit = slideOutHorizontally(targetOffsetX = { -it }) + fadeOut(tween(140)),
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxHeight()
                                .focusGroup()
                                .focusProperties {
                                    @Suppress("DEPRECATION")
                                    exit = { if (isNavRailPeeking) FocusRequester.Cancel else FocusRequester.Default }
                                }
                        ) {
                            AvpNavRail(
                                selected = selectedSection,
                                isHidden = true,
                                pipTitle = if (isPipMode && activeSession != null) activeSession.currentItem.name else null,
                                initialFocusRequester = peekRailFocusRequester,
                                onToggleHideRail = {
                                    dismissPeekRail()
                                    viewModel.setNavRailHidden(false)
                                },
                                onExpandPip = {
                                    dismissPeekRail()
                                    viewModel.exitPipMode()
                                },
                                onClosePip = viewModel::closePlayer,
                                iptvSource = iptvSource,
                                onSelectIptvSource = { src ->
                                    dismissPeekRail()
                                    viewModel.selectIptvSource(src)
                                    viewModel.selectSection(NavSection.IPTV)
                                },
                                onSelect = { section ->
                                    dismissPeekRail()
                                    viewModel.selectSection(section)
                                }
                            )
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(AvpColors.Primary.copy(alpha = 0.55f))
                            )
                        }
                    }
                }
            }

            LaunchedEffect(isPipMode, activeSession != null) {
                if (!isPipMode || activeSession == null) {
                    pipDragX = 0f
                    pipDragY = 0f
                    isDraggingPip = false
                }
            }

            // Always kept in the same composition slot so shrinking/expanding PiP NEVER restarts VLC!
            if (activeSession != null) {
                val density = LocalDensity.current
                val rootW = constraints.maxWidth.toFloat()
                val rootH = constraints.maxHeight.toFloat()
                val pipW = with(density) { 320.dp.toPx() }
                val pipH = with(density) { 206.dp.toPx() }
                val marginPx = with(density) { 24.dp.toPx() }
                val swipeThrowPx = with(density) { 40.dp.toPx() }

                val leftX = marginPx
                val rightX = (rootW - pipW - marginPx).coerceAtLeast(marginPx)
                val topY = marginPx
                val bottomY = (rootH - pipH - marginPx).coerceAtLeast(marginPx)

                val cornerX = if (pipCorner == PipCorner.TOP_END || pipCorner == PipCorner.BOTTOM_END) rightX else leftX
                val cornerY = if (pipCorner == PipCorner.BOTTOM_START || pipCorner == PipCorner.BOTTOM_END) bottomY else topY

                val targetX = (cornerX + pipDragX).coerceIn(0f, (rootW - pipW).coerceAtLeast(0f))
                val targetY = (cornerY + pipDragY).coerceIn(0f, (rootH - pipH).coerceAtLeast(0f))

                val animatedPipXState = animateFloatAsState(
                    targetValue = targetX,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "pipX"
                )
                val animatedPipYState = animateFloatAsState(
                    targetValue = targetY,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "pipY"
                )

                PlayerScreen(
                    session = activeSession,
                    settings = settings,
                    isPipMode = isPipMode,
                    onEnterPip = viewModel::enterPipMode,
                    onExitPip = viewModel::exitPipMode,
                    onPipDrag = { dx, dy ->
                        isDraggingPip = true
                        val maxX = (rootW - pipW).coerceAtLeast(0f) - cornerX
                        val maxY = (rootH - pipH).coerceAtLeast(0f) - cornerY
                        pipDragX = (pipDragX + dx).coerceIn(-cornerX, maxX)
                        pipDragY = (pipDragY + dy).coerceIn(-cornerY, maxY)
                    },
                    onPipDragEnd = { totalDx, totalDy ->
                        val dropCenterX = (cornerX + pipDragX) + (pipW / 2f)
                        val dropCenterY = (cornerY + pipDragY) + (pipH / 2f)
                        val newRight = when {
                            totalDx > swipeThrowPx -> true
                            totalDx < -swipeThrowPx -> false
                            else -> dropCenterX > (rootW / 2f)
                        }
                        val newBottom = when {
                            totalDy > swipeThrowPx -> true
                            totalDy < -swipeThrowPx -> false
                            else -> dropCenterY > (rootH / 2f)
                        }
                        pipCorner = when {
                            !newBottom && !newRight -> PipCorner.TOP_START
                            !newBottom && newRight -> PipCorner.TOP_END
                            newBottom && !newRight -> PipCorner.BOTTOM_START
                            else -> PipCorner.BOTTOM_END
                        }
                        pipDragX = 0f
                        pipDragY = 0f
                        isDraggingPip = false
                    },
                    onSaveProgress = viewModel::saveWatchProgress,
                    onPlayNext = viewModel::playNextInPlaylist,
                    onPlayPrevious = viewModel::playPreviousInPlaylist,
                    onJumpToLastChannel = viewModel::jumpToLastChannel,
                    onReportDeadIptvChannel = viewModel::reportDeadIptvChannel,
                    isLocked = isLocked,
                    onExit = viewModel::closePlayer,
                    modifier = if (isPipMode) {
                        Modifier
                            .align(Alignment.TopStart)
                            .offset {
                                val x = if (isDraggingPip) targetX else animatedPipXState.value
                                val y = if (isDraggingPip) targetY else animatedPipYState.value
                                IntOffset(x.roundToInt(), y.roundToInt())
                            }
                            .width(320.dp)
                            .height(206.dp)
                    } else {
                        Modifier.fillMaxSize()
                    }
                )
            }

            if (isLocked) {
                PasswordLockScreen(
                    onUnlockAttempt = viewModel::tryUnlockApp
                )
            }
        }

        // Sleek floating toast notification (isolated so toast updates never recompose the app root)
        AvpToastOverlay(
            viewModel = viewModel,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(28.dp)
        )
    }
}

@Composable
private fun AvpToastOverlay(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val toastMessage by viewModel.toastMessage.collectAsState()
    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(2600)
            viewModel.clearToast()
        }
    }
    AnimatedVisibility(
        visible = toastMessage != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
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

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
private fun PasswordLockScreen(
    onUnlockAttempt: (String) -> Boolean
) {
    var password by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }
    val passwordFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(50)
        runCatching { passwordFocus.requestFocus() }
    }

    // Consume Back presses while locked so they cannot interact with any underlying PlayerScreen
    BackHandler(enabled = true) {}

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AvpColors.AmbientBackdrop)
            .focusGroup()
            .focusProperties {
                @Suppress("DEPRECATION")
                exit = { FocusRequester.Cancel }
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            },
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
                text = str(R.string.app_locked),
                style = MaterialTheme.typography.headlineMedium,
                color = AvpColors.TextPrimary
            )
            Text(
                text = str(R.string.enter_password_continue),
                style = MaterialTheme.typography.bodyMedium,
                color = AvpColors.TextSecondary
            )

            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    showError = false
                },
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
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(passwordFocus)
            )

            if (showError) {
                Text(
                    text = str(R.string.incorrect_password),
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
                    Text(str(R.string.action_unlock), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AvpNavRail(
    selected: NavSection,
    isHidden: Boolean,
    pipTitle: String?,
    initialFocusRequester: FocusRequester? = null,
    onToggleHideRail: () -> Unit,
    onExpandPip: () -> Unit,
    onClosePip: () -> Unit,
    iptvSource: IptvSource = IptvSource.COUNTRIES,
    onSelectIptvSource: (IptvSource) -> Unit = {},
    onSelect: (NavSection) -> Unit
) {
    var railHasFocus by remember { mutableStateOf(false) }
    // IPTV is a drop-down: Countries plus one entry per FAST service
    var iptvExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(selected == NavSection.IPTV) }
    val railAlphaState = animateFloatAsState(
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
            .graphicsLayer { alpha = railAlphaState.value }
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
                    text = str(R.string.app_tagline),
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
            modifier = if (selected == NavSection.FAVORITES && initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier,
            onClick = { onSelect(NavSection.FAVORITES) }
        )
        NavRailItem(
            icon = Icons.Rounded.Lan,
            label = NavSection.NETWORK.label,
            selected = selected == NavSection.NETWORK,
            accent = AvpColors.Primary,
            modifier = if (selected == NavSection.NETWORK && initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier,
            onClick = { onSelect(NavSection.NETWORK) }
        )
        NavRailItem(
            icon = Icons.Rounded.History,
            label = NavSection.RECENT.label,
            selected = selected == NavSection.RECENT,
            accent = AvpColors.Secondary,
            modifier = if (selected == NavSection.RECENT && initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier,
            onClick = { onSelect(NavSection.RECENT) }
        )
        NavRailItem(
            icon = Icons.Rounded.LiveTv,
            label = NavSection.IPTV.label,
            selected = selected == NavSection.IPTV,
            accent = Color(0xFF9B7BFF),
            modifier = if (selected == NavSection.IPTV && initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier,
            trailingIcon = if (iptvExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            onClick = {
                if (selected != NavSection.IPTV) {
                    iptvExpanded = true
                    onSelect(NavSection.IPTV)
                } else {
                    iptvExpanded = !iptvExpanded
                }
            }
        )

        if (iptvExpanded) {
            // Scrolls on its own so a long list of services never pushes Settings off screen
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IptvSource.entries.forEach { source ->
                    NavRailSubItem(
                        label = if (source == IptvSource.COUNTRIES) str(R.string.iptv_source_countries) else source.label,
                        selected = selected == NavSection.IPTV && iptvSource == source,
                        accent = Color(0xFF9B7BFF),
                        onClick = { onSelectIptvSource(source) }
                    )
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        if (pipTitle != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AvpColors.Primary.copy(alpha = 0.16f))
                    .border(1.dp, AvpColors.Primary.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = str(R.string.now_playing),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = AvpColors.Secondary,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = pipTitle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Surface(
                        onClick = onExpandPip,
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = AvpColors.Primary,
                            focusedContainerColor = AvpColors.PrimaryGlow,
                            contentColor = Color.White,
                            focusedContentColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.OpenInFull, contentDescription = str(R.string.cd_expand), modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str(R.string.full_screen), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Surface(
                        onClick = onClosePip,
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = AvpColors.SurfaceElevated,
                            focusedContainerColor = AvpColors.Danger,
                            contentColor = AvpColors.TextSecondary,
                            focusedContentColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = str(R.string.close_pip), modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str(R.string.close_pip), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        NavRailItem(
            icon = if (isHidden) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft,
            label = if (isHidden) str(R.string.action_unhide) else str(R.string.action_hide),
            selected = false,
            accent = AvpColors.Primary,
            onClick = onToggleHideRail
        )

        NavRailItem(
            icon = Icons.Rounded.Settings,
            label = NavSection.SETTINGS.label,
            selected = selected == NavSection.SETTINGS,
            accent = AvpColors.TextSecondary,
            modifier = if (selected == NavSection.SETTINGS && initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier,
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
    modifier: Modifier = Modifier,
    trailingIcon: ImageVector? = null,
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
        modifier = modifier.fillMaxWidth()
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
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            if (trailingIcon != null) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = AvpColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** A compact entry under an expanded rail item (the IPTV sources). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun NavRailSubItem(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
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
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (selected) accent else AvpColors.TextSecondary.copy(alpha = 0.35f))
            )
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
    }
}
