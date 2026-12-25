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
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayCircleFilled
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.data.prefs.SettingsRepository.Keys
import com.avp.tv.i18n.str
import com.avp.tv.player.PlayerScreen
import com.avp.tv.ui.MainViewModel
import com.avp.tv.ui.browser.FileBrowserScreen
import com.avp.tv.ui.components.AvpContextDialog
import com.avp.tv.ui.components.AvpDialogActionRow
import com.avp.tv.ui.iptv.IptvScreen
import com.avp.tv.ui.iptv.ChannelListDialog
import com.avp.tv.ui.settings.SettingsScreen
import com.avp.tv.ui.theme.AvpColors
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

    val appContext = LocalContext.current
    val onTv = remember { appContext.isTv }
    val liveTab by viewModel.liveTab.collectAsStateWithLifecycle()
    val isSearchOpen by viewModel.searchOpen.collectAsStateWithLifecycle()
    val isHelpOpen by viewModel.helpOpen.collectAsStateWithLifecycle()
    var switchingLists by remember { mutableStateOf(false) }
    var managingLists by remember { mutableStateOf(false) }
    val pickerItem by viewModel.listPicker.collectAsStateWithLifecycle()
    fun isLocked(): Boolean =
        settings.passwordProtectEnabled && settings.appPassword.isNotBlank() && !isAppUnlocked

    fun canNavigateBackInMainApp(): Boolean {
        val tab = topTab(selectedSection, isBrowserOpen, isSearchOpen, isHelpOpen)
        return isHelpOpen || isBrowserOpen || tab != startTab(settings.hiddenSections) || (tab == TopTab.LIVE &&
            liveTab == LiveTab.BROWSE && (isIptvCountryOpen || !viewModel.home.value?.channels.isNullOrEmpty()))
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
                if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                    if (settingsLoaded && isLocked()) return@onPreviewKeyEvent false
                    if (isPipMode && playbackSession != null && native.keyCode == KeyEvent.KEYCODE_MENU) {
                        viewModel.exitPipMode()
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

            // Authoritative root-level BackHandler (for Android gesture back & non-key Back dispatch):
            // Goes back one step; only exits the app on the first page.
            BackHandler(enabled = showMainApp && canNavigateBackInMainApp()) {
                viewModel.goBack()
            }

            if (showMainApp) {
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
            if (country == null) viewModel.goBack() else viewModel.selectIptvCountry(country, index)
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
        directory = viewModel.channelDirectory,
        onRefresh = { viewModel.loadIptv(forceRefresh = true) }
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

/** The page under the top menu. */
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
