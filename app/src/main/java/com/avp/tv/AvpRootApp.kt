package com.avp.tv

import androidx.compose.ui.platform.LocalContext
import com.avp.tv.ui.modern.isTv
import com.avp.tv.ui.LiveTab
import com.avp.tv.ui.modern.startTab
import com.avp.tv.ui.modern.topTab
import com.avp.tv.ui.modern.TopTab
import com.avp.tv.ui.modern.LiveTvNote
import com.avp.tv.ui.modern.HelpPage
import com.avp.tv.ui.modern.SearchPage
import com.avp.tv.ui.modern.ModernShell
import com.avp.tv.ui.modern.ModernLiveTv
import com.avp.tv.ui.modern.ModernLibrary
import com.avp.tv.ui.modern.ModernHome
import android.os.Build
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PlayCircleFilled
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import com.avp.tv.data.iptv.IptvSource
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.data.prefs.SettingsRepository.Keys
import com.avp.tv.i18n.str
import com.avp.tv.player.PlayerScreen
import com.avp.tv.ui.MainViewModel
import com.avp.tv.ui.NavSection
import com.avp.tv.ui.browser.FileBrowserScreen
import com.avp.tv.ui.components.AvpContextDialog
import com.avp.tv.ui.components.AvpDialogActionRow
import com.avp.tv.ui.favorites.FavoritesScreen
import com.avp.tv.ui.home.HomeScreen
import com.avp.tv.ui.iptv.IptvScreen
import com.avp.tv.ui.iptv.ChannelListDialog
import com.avp.tv.ui.network.NetworkScreen
import com.avp.tv.ui.recent.ContinueWatchingScreen
import com.avp.tv.ui.settings.SettingsScreen
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

private enum class PipCorner {
    TOP_START, TOP_END, BOTTOM_START, BOTTOM_END
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun AvpRootApp(viewModel: MainViewModel) {
    val selectedSection by viewModel.selectedSection.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val settingsLoaded by viewModel.settingsLoaded.collectAsStateWithLifecycle()
    val isAppUnlocked by viewModel.isAppUnlocked.collectAsStateWithLifecycle()
    val playbackSession by viewModel.playbackSession.collectAsStateWithLifecycle()
    val isPipMode by viewModel.isPipMode.collectAsStateWithLifecycle()
    val isBrowserOpen by remember(viewModel) {
        viewModel.browserState.map { it.server != null }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val isIptvCountryOpen by remember(viewModel) {
        viewModel.iptvState.map { it.selectedCountry != null }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val iptvSource by remember(viewModel) {
        viewModel.iptvState.map { it.source }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = IptvSource.COUNTRIES)

    val compact = LocalConfiguration.current.screenWidthDp < 600
    val modern = settings.modernLayout
    val appContext = LocalContext.current
    val onTv = remember { appContext.isTv }
    val liveTab by viewModel.liveTab.collectAsStateWithLifecycle()
    val isSearchOpen by viewModel.searchOpen.collectAsStateWithLifecycle()
    val isHelpOpen by viewModel.helpOpen.collectAsStateWithLifecycle()
    val isNavRailHidden = !modern && (settings.navRailHidden || compact)
    var switchingLists by remember { mutableStateOf(false) }
    var managingLists by remember { mutableStateOf(false) }
    val pickerItem by viewModel.listPicker.collectAsStateWithLifecycle()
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

    fun isLocked(): Boolean =
        settings.passwordProtectEnabled && settings.appPassword.isNotBlank() && !isAppUnlocked

    fun dismissPeekRail() {
        if (isNavRailPeeking) {
            lastPeekDismissMs = System.currentTimeMillis()
            isNavRailPeeking = false
        }
    }

    fun canNavigateBackInMainApp(): Boolean {
        if (modern) {
            val tab = topTab(selectedSection, isBrowserOpen, isSearchOpen, isHelpOpen)
            return isHelpOpen || isBrowserOpen || tab != startTab(settings.hiddenSections) || (tab == TopTab.LIVE &&
                liveTab == LiveTab.BROWSE && (isIptvCountryOpen || !viewModel.home.value?.channels.isNullOrEmpty()))
        }
        if (isNavRailHidden && isNavRailPeeking) return true
        if (selectedSection == NavSection.IPTV && viewModel.iptvState.value.searchQuery.isNotEmpty()) return true
        if (isBrowserOpen) return true
        if (selectedSection == NavSection.IPTV && isIptvCountryOpen) return true
        return false
    }

    fun performBackInMainApp(): Boolean {
        if (modern) return viewModel.goBack()
        if (isNavRailHidden && isNavRailPeeking) {
            dismissPeekRail()
            return true
        }
        if (selectedSection == NavSection.IPTV && viewModel.iptvState.value.searchQuery.isNotEmpty()) {
            viewModel.updateIptvSearch("")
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
            .then(
                when {
                    settings.highContrast -> Modifier.background(Color.Black)
                    Build.MANUFACTURER.equals("Amazon", true) -> Modifier.background(AvpColors.Background)
                    else -> Modifier.background(AvpColors.AmbientBackdrop)
                }
            )
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                val showingMain = playbackSession == null || isPipMode
                if (native.action == KeyEvent.ACTION_DOWN && native.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    navKeyTracker.lastLeftArrowMs = System.currentTimeMillis()
                }
                if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                    if (settingsLoaded && isLocked()) return@onPreviewKeyEvent false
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
        // Until DataStore has loaded the lock state (<15ms), only the backdrop shows.
        if (settingsLoaded) {
            val isLocked = isLocked()
            val pending by viewModel.resumeRequest.collectAsStateWithLifecycle()
            if (!isLocked) pending?.let { request ->
                AvpContextDialog(request.currentItem.name, onDismiss = { viewModel.resolveResume(null) }) { focus ->
                    AvpDialogActionRow(Icons.Rounded.PlayCircleFilled,
                        str(R.string.continue_watching) + "  " + FileFormatUtils.formatDuration(request.startPositionMs),
                        modifier = Modifier.focusRequester(focus)) { viewModel.resolveResume(true) }
                    AvpDialogActionRow(Icons.Rounded.History, str(R.string.play_from_beginning)) { viewModel.resolveResume(false) }
                    AvpDialogActionRow(Icons.Rounded.Close, str(R.string.action_cancel)) { viewModel.resolveResume(null) }
                }
            }
            val activeSession = playbackSession
            val showMainApp = !isLocked && (activeSession == null || isPipMode)
            val pipTitle = if (isPipMode) activeSession?.currentItem?.name else null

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
                if (modern) {
                    val tab = topTab(selectedSection, isBrowserOpen, isSearchOpen, isHelpOpen)
                    ModernShell(
                        selected = tab,
                        hidden = settings.hiddenSections,
                        pageKey = "$tab $isBrowserOpen $isIptvCountryOpen",
                        pipTitle = pipTitle,
                        onSelect = viewModel::openTab,
                        onExpandPip = viewModel::exitPipMode,
                        onClosePip = viewModel::closePlayer,
                        previews = settings.takeIf { it.channelPreview && onTv },
                        note = { modifier, short ->
                            if (tab == TopTab.LIVE) LiveTvNote(viewModel, modifier, short) else Spacer(modifier)
                        }
                    ) { ModernPane(viewModel, settings, tab, isBrowserOpen && !isHelpOpen) { managingLists = true } }
                } else Box(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        if (!isNavRailHidden) {
                            // Docked Left Navigation Rail (normal mode)
                            AvpNavRail(
                                selected = selectedSection,
                                isHidden = false,
                                pipTitle = pipTitle,
                                onToggleHideRail = {
                                    lastPeekDismissMs = System.currentTimeMillis()
                                    isNavRailPeeking = false
                                    viewModel.setPref(Keys.NAV_RAIL_HIDDEN, true)
                                },
                                onExpandPip = viewModel::exitPipMode,
                                onClosePip = viewModel::closePlayer,
                                hiddenSections = settings.hiddenSections,
                                iptvSource = iptvSource,
                                onChannelLists = { managingLists = true },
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
                            ContentPane(viewModel, settings, selectedSection, isBrowserOpen)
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
                                pipTitle = pipTitle,
                                initialFocusRequester = peekRailFocusRequester,
                                onToggleHideRail = {
                                    dismissPeekRail()
                                    viewModel.setPref(Keys.NAV_RAIL_HIDDEN, false)
                                },
                                onExpandPip = {
                                    dismissPeekRail()
                                    viewModel.exitPipMode()
                                },
                                onClosePip = viewModel::closePlayer,
                                hiddenSections = settings.hiddenSections,
                                iptvSource = iptvSource,
                                onChannelLists = { managingLists = true },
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

                val playerFavorites by viewModel.favoriteUris.collectAsStateWithLifecycle()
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
                    onChannelWatched = viewModel::recordChannelWatch,
                    onPlayNext = viewModel::playNextInPlaylist,
                    onPlayPrevious = viewModel::playPreviousInPlaylist,
                    onJumpToLastChannel = viewModel::jumpToLastChannel,
                    channelNumbers = viewModel.channelDirectory.numbers.collectAsStateWithLifecycle().value,
                    onTuneChannel = viewModel::playInPlaylist,
                    onReportDeadIptvChannel = viewModel::reportDeadIptvChannel,
                    isFavoriteChannel = activeSession.currentItem.fullUri in playerFavorites,
                    isPinnedChannel = activeSession.currentItem.fullUri in settings.pinnedIptvChannels,
                    onToggleFavoriteChannel = viewModel::toggleFavoritePlayingChannel,
                    onSwitchChannelList = { switchingLists = true },
                    onAddChannelToList = viewModel::choosePlayingChannelList,
                    onTogglePinChannel = viewModel::togglePinPlayingChannel,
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

            if (!isLocked && (managingLists || switchingLists || pickerItem != null)) {
                val lists by viewModel.channelLists.collectAsStateWithLifecycle()
                val groups by viewModel.iptvState.collectAsStateWithLifecycle()
                ChannelListDialog(lists, pickerItem, viewModel::updateChannelLists,
                    switching = switchingLists, groups = groups.countries, onDismiss = {
                        switchingLists = false
                        managingLists = false
                        viewModel.listPicker.value = null
                    })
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

/** The page next to the menu: the open folder, or the section picked in the menu. */
@Composable
private fun ContentPane(
    viewModel: MainViewModel,
    settings: AppSettings,
    selectedSection: NavSection,
    isBrowserOpen: Boolean
) {
    val activePaneKey = if (isBrowserOpen) "BROWSER" else selectedSection.name
    Crossfade(
        targetState = activePaneKey,
        animationSpec = tween(durationMillis = 120),
        label = "paneTransition"
    ) { pane ->
        if (pane == "BROWSER") {
            if (isBrowserOpen) BrowserPane(viewModel, settings)
        } else {
            val targetSection = NavSection.entries.firstOrNull { it.name == pane } ?: selectedSection
            when (targetSection) {
                NavSection.HOME -> HomeScreen(viewModel)
                NavSection.FAVORITES -> {
                    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
                    FavoritesScreen(
                        favorites = favorites,
                        onOpenFavorite = viewModel::openFavorite,
                        onMoveFavorite = viewModel::moveFavorite,
                        onRenameFavorite = viewModel::renameFavorite,
                        onRemoveFavorite = viewModel::removeFavorite
                    )
                }

                NavSection.NETWORK -> {
                    val servers by viewModel.servers.collectAsStateWithLifecycle()
                    val discoveredDevices by viewModel.discoveredDevices.collectAsStateWithLifecycle()
                    val isScanningLan by viewModel.isScanningLan.collectAsStateWithLifecycle()
                    NetworkScreen(
                        servers = servers,
                        discoveredDevices = discoveredDevices,
                        isScanning = isScanningLan,
                        onOpenServer = { viewModel.openServer(it) },
                        onOpenDiscoveredDevice = viewModel::openDiscoveredDevice,
                        onSaveServer = { viewModel.saveServer(it) },
                        onDeleteServer = viewModel::deleteServer,
                        onTestConnection = viewModel::testServerConnection,
                        onStartScan = {
                            if (isScanningLan) viewModel.stopLanDiscovery()
                            else viewModel.startLanDiscovery()
                        },
                        onPlayDirectUrl = viewModel::playDirectUrl
                    )
                }

                NavSection.RECENT -> {
                    val watchHistory by viewModel.watchHistory.collectAsStateWithLifecycle()
                    ContinueWatchingScreen(
                        history = watchHistory,
                        onResume = viewModel::playFromHistory,
                        onOpenFolder = viewModel::openFolderFromHistory,
                        onRemoveItem = viewModel::removeFromHistory,
                        onDeleteItem = viewModel::deleteFromHistory,
                        onClearHistory = viewModel::clearWatchHistory
                    )
                }

                NavSection.IPTV -> IptvPane(viewModel, settings)

                NavSection.SETTINGS -> SettingsPane(viewModel, settings)
            }
        }
    }
}

@Composable
private fun BrowserPane(viewModel: MainViewModel, settings: AppSettings) {
    val browserState by viewModel.browserState.collectAsStateWithLifecycle()
    val favoriteUris by viewModel.favoriteUris.collectAsStateWithLifecycle()
    val watchHistoryMap by viewModel.watchHistoryMap.collectAsStateWithLifecycle()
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
        onSetSortOrder = viewModel::setSortOrder,
        onToggleViewMode = viewModel::toggleViewMode,
        onRefresh = viewModel::refreshCurrentDirectory,
        onSearchQueryChange = viewModel::updateSearchQuery
    )
}

@Composable
private fun IptvPane(viewModel: MainViewModel, settings: AppSettings) {
    val iptvState by viewModel.iptvState.collectAsStateWithLifecycle()
    val favoriteUris by viewModel.favoriteUris.collectAsStateWithLifecycle()
    IptvScreen(
        state = iptvState,
        favoriteUris = favoriteUris,
        pinnedCountries = settings.pinnedIptvCountries,
        pinnedChannels = settings.pinnedIptvChannels,
        hiddenChannels = settings.hiddenIptvChannels,
        channelGridView = settings.iptvChannelGridView,
        onToggleChannelGridView = { viewModel.setPref(Keys.IPTV_CHANNEL_GRID_VIEW, !settings.iptvChannelGridView) },
        onSelectCountry = { country, index ->
            // The arrow on the page goes back to where the list was opened from, like Back on the remote.
            if (country == null && settings.modernLayout) viewModel.goBack() else viewModel.selectIptvCountry(country, index)
        },
        onPlayChannel = viewModel::playIptvChannel,
        onAddToList = viewModel::chooseChannelList,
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
        directory = viewModel.channelDirectory,
        loadSearchSource = viewModel::loadSearchSource,
        onRefresh = { viewModel.loadIptv(forceRefresh = true) },
        onAddCustomM3uUrl = viewModel::addCustomIptvUrl
    )
}

@Composable
private fun SettingsPane(viewModel: MainViewModel, settings: AppSettings) {
    SettingsScreen(
        settings = settings,
        prefs = viewModel,
        onSetPasswordProtectEnabled = viewModel::setPasswordProtectEnabled,
        onSetAppPassword = viewModel::setAppPassword,
        onResetEnhancements = viewModel::resetEnhancements,
        onClearCache = viewModel::clearDirectoryCache,
        onClearHistory = viewModel::clearWatchHistory
    )
}

/** The page under the top menu of the new layout. */
@Composable
private fun ModernPane(
    viewModel: MainViewModel, settings: AppSettings, tab: TopTab, isBrowserOpen: Boolean, onChannelLists: () -> Unit
) {
    Crossfade(if (isBrowserOpen) null else tab, animationSpec = tween(120), label = "page") { page ->
        when (page) {
            null -> if (isBrowserOpen) BrowserPane(viewModel, settings)
            TopTab.HOME -> ModernHome(viewModel)
            TopTab.LIVE -> ModernLiveTv(viewModel, onChannelLists) { IptvPane(viewModel, settings) }
            TopTab.LIBRARY -> ModernLibrary(viewModel)
            TopTab.SEARCH -> SearchPage(
                viewModel, settings.hiddenIptvChannels,
                showFiles = TopTab.LIBRARY.isShown(settings.hiddenSections),
                showChannels = TopTab.LIVE.isShown(settings.hiddenSections)
            )
            TopTab.SETTINGS -> SettingsPane(viewModel, settings)
            TopTab.HELP -> HelpPage(settings.hiddenSections)
        }
    }
}
