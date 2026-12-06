package com.avp.tv.player

import android.app.Activity
import android.util.LruCache
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.iptv.ChannelNowNext
import com.avp.tv.data.model.ColorPreset
import com.avp.tv.data.model.DeinterlaceMode
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.SharpeningLevel
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.ui.PlaybackSession
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.videolan.libvlc.util.VLCVideoLayout
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PlayerScreen(
    session: PlaybackSession,
    settings: AppSettings,
    epgNowNext: Map<String, ChannelNowNext> = emptyMap(),
    onSaveProgress: (positionMs: Long, durationMs: Long) -> Unit,
    onPlayNext: () -> Boolean,
    onPlayPrevious: () -> Boolean,
    onSwitchToPlaylistIndex: (Int) -> Boolean = { false },
    onJumpToLastChannel: () -> Boolean = { false },
    onReportDeadIptvChannel: (String) -> Unit = {},
    onSetSharpening: (SharpeningLevel) -> Unit,
    onSetDebanding: (Boolean) -> Unit,
    onSetColorPreset: (ColorPreset) -> Unit,
    onSetDeinterlace: (DeinterlaceMode) -> Unit,
    onSetAutoFrameRate: (Boolean) -> Unit,
    onResetEnhancements: () -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    // Keep one stable VlcPlayerController instance for the lifetime of PlayerScreen
    // so toggling enhancements NEVER destroys the player or detaches VLCVideoLayout!
    val controller = remember { VlcPlayerController(context, settings) }
    val uiState by controller.uiState.collectAsState()
    var matchedRefreshHz by remember { mutableStateOf<Float?>(null) }
    var showMiniGuide by remember { mutableStateOf(false) }
    var upNextDismissed by remember(session.currentItem.fullUri) { mutableStateOf(false) }

    // Auto-flag dead IPTV streams when LibVLC reports a playback error
    LaunchedEffect(uiState.errorMessage, session.currentItem.fullUri, session.isIptv) {
        if (session.isIptv && !uiState.errorMessage.isNullOrBlank()) {
            onReportDeadIptvChannel(session.currentItem.fullUri)
        }
    }

    // Apply enhancement changes live to the active controller without recreating it
    LaunchedEffect(
        settings.sharpeningLevel,
        settings.debandingEnabled,
        settings.colorPreset,
        settings.deinterlaceMode
    ) {
        controller.updateEnhancements(settings)
    }

    // Auto Frame-Rate Matching (HDMI Display.Mode switching)
    LaunchedEffect(settings.autoFrameRateMatch, uiState.videoFps) {
        if (settings.autoFrameRateMatch && uiState.videoFps > 10f) {
            matchedRefreshHz = FrameRateMatcher.applyForVideoFps(activity, uiState.videoFps)
        } else {
            FrameRateMatcher.resetToDefault(activity)
            matchedRefreshHz = null
        }
    }

    DisposableEffect(activity) {
        onDispose {
            FrameRateMatcher.resetToDefault(activity)
        }
    }

    // In-memory LRU cache of live-captured video frames (bucketed every 5s)
    val frameCache = remember(session.currentItem.fullUri) { LruCache<Long, ImageBitmap>(80) }
    fun bucketFor(ms: Long): Long = (ms.coerceAtLeast(0L) / 5000L) * 5000L

    var showControls by remember { mutableStateOf(true) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var showAudioSyncOverlay by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showEnhancePanel by remember { mutableStateOf(false) }
    var isProgressBarFocused by remember { mutableStateOf(false) }
    var consumedBackDown by remember { mutableStateOf(false) }
    var consumedCenterDown by remember { mutableStateOf(false) }

    // --- Pause-on-Scrub State ---
    var isScrubbing by remember { mutableStateOf(false) }
    var startedScrubWithHudHidden by remember { mutableStateOf(false) }
    var wasPlayingBeforeScrub by remember { mutableStateOf(true) }
    var scrubOriginMs by remember { mutableLongStateOf(0L) }
    var scrubTargetMs by remember { mutableLongStateOf(0L) }
    var lastDecodedSeekMs by remember { mutableLongStateOf(-1L) }
    var scrubSpeedTier by remember { mutableIntStateOf(1) }
    var activeScrubDir by remember { mutableIntStateOf(0) } // -1 left, +1 right, 0 idle
    var previewThumb by remember { mutableStateOf<ImageBitmap?>(null) }

    var holdScrubJob by remember { mutableStateOf<Job?>(null) }
    var autoResumeScrubJob by remember { mutableStateOf<Job?>(null) }

    val rootFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }
    val progressBarFocusRequester = remember { FocusRequester() }

    val baseSkipMs = settings.skipIntervalSeconds * 1000L

    fun pingControls(show: Boolean = true) {
        lastInteractionMs = System.currentTimeMillis()
        if (show) showControls = true
    }

    fun clampPos(ms: Long): Long {
        val dur = uiState.durationMs
        return if (dur > 0L) ms.coerceIn(0L, dur) else ms.coerceAtLeast(0L)
    }

    fun captureAndCacheFrame(timestampMs: Long) {
        controller.capturePreviewFrame { captured ->
            if (captured != null) {
                frameCache.put(bucketFor(timestampMs), captured)
                previewThumb = captured
            }
        }
    }

    fun confirmScrubAndPlay() {
        holdScrubJob?.cancel()
        autoResumeScrubJob?.cancel()
        activeScrubDir = 0
        scrubSpeedTier = 1
        if (isScrubbing) {
            val target = clampPos(scrubTargetMs)
            if (abs(target - lastDecodedSeekMs) > 500L) {
                controller.seekTo(target)
            }
            isScrubbing = false
            controller.play()
            showControls = false
            lastInteractionMs = System.currentTimeMillis()
        }
    }

    fun cancelScrub() {
        holdScrubJob?.cancel()
        autoResumeScrubJob?.cancel()
        activeScrubDir = 0
        scrubSpeedTier = 1
        if (isScrubbing) {
            isScrubbing = false
            controller.seekTo(scrubOriginMs)
            if (wasPlayingBeforeScrub) {
                controller.play()
            }
        }
    }

    fun startScrubHold(direction: Int) {
        autoResumeScrubJob?.cancel()
        lastInteractionMs = System.currentTimeMillis()
        val dur = uiState.durationMs

        if (!isScrubbing) {
            // Pause immediately on scrub start (do NOT stop!)
            startedScrubWithHudHidden = !showControls
            wasPlayingBeforeScrub = uiState.isPlaying
            controller.pause()
            val start = uiState.positionMs
            scrubOriginMs = start
            scrubTargetMs = start
            lastDecodedSeekMs = start
            isScrubbing = true
            // Immediately capture current frame so preview window is populated right away
            captureAndCacheFrame(start)
        }

        // Immediate crisp initial step (±10s or configured skip interval)
        scrubTargetMs = clampPos(scrubTargetMs + direction * baseSkipMs)
        scrubSpeedTier = 1
        activeScrubDir = direction

        // Use cached frame immediately if we already visited this timestamp
        frameCache.get(bucketFor(scrubTargetMs))?.let { previewThumb = it }

        holdScrubJob?.cancel()
        holdScrubJob = scope.launch {
            // Wait ~0.45s before engaging smooth high-speed acceleration
            delay(450)
            if (!isActive || activeScrubDir != direction) return@launch
            val holdStartMs = System.currentTimeMillis()

            val tickMs = 40L
            while (isActive && activeScrubDir == direction) {
                val heldSec = (System.currentTimeMillis() - holdStartMs) / 1000f
                val (tier, stepPerTickMs) = when {
                    heldSec < 0.8f -> 2 to maxOf(3_000L, dur / 400L)
                    heldSec < 1.8f -> 3 to maxOf(9_000L, dur / 180L)
                    else -> 4 to maxOf(20_000L, dur / 90L)
                }
                scrubSpeedTier = tier
                scrubTargetMs = clampPos(scrubTargetMs + direction * stepPerTickMs)
                frameCache.get(bucketFor(scrubTargetMs))?.let { previewThumb = it }
                lastInteractionMs = System.currentTimeMillis()
                delay(tickMs)
            }
        }
    }

    fun stopScrubHold() {
        holdScrubJob?.cancel()
        activeScrubDir = 0
        scrubSpeedTier = 1
        // When scrubbing directly with HUD hidden: auto-play the moment you release the arrow!
        // When scrubbing from inside the HUD: stay paused on the frame until you press OK / Play.
        if (isScrubbing && startedScrubWithHudHidden) {
            autoResumeScrubJob?.cancel()
            autoResumeScrubJob = scope.launch {
                delay(180L)
                if (activeScrubDir == 0 && isScrubbing && startedScrubWithHudHidden) {
                    confirmScrubAndPlay()
                }
            }
        }
    }

    // Live paused keyframe decoder + PixelCopy preview updater:
    // While scrubbing (paused), periodically seeks LibVLC to scrubTargetMs and captures the exact decoded frame
    // into the little preview window above the scroller!
    LaunchedEffect(isScrubbing) {
        if (!isScrubbing) return@LaunchedEffect
        while (isActive && isScrubbing) {
            val target = clampPos(scrubTargetMs)
            if (abs(target - lastDecodedSeekMs) >= 1_000L) {
                lastDecodedSeekMs = target
                controller.seekTo(target)
                // Give LibVLC a brief moment to decode the keyframe onto the SurfaceView
                delay(if (activeScrubDir != 0) 200L else 140L)
                if (isActive && isScrubbing) {
                    captureAndCacheFrame(target)
                    // Second pass capture for high-bitrate 4K/SMB keyframes that take slightly longer
                    if (activeScrubDir == 0) {
                        delay(220L)
                        if (isActive && isScrubbing && abs(scrubTargetMs - target) < 1_000L) {
                            captureAndCacheFrame(target)
                        }
                    }
                }
            } else {
                delay(50L)
            }
        }
    }

    // Play current media whenever session item changes
    LaunchedEffect(session.currentItem.fullUri, session.startPositionMs) {
        isScrubbing = false
        activeScrubDir = 0
        previewThumb = null
        frameCache.evictAll()
        controller.playMedia(
            uriString = session.currentItem.fullUri,
            sidecarSubtitles = session.sidecarSubtitles,
            startPositionMs = session.startPositionMs
        )
        pingControls(true)
    }

    // Auto-hide HUD after 5s of inactivity while playing & not scrubbing
    LaunchedEffect(
        showControls,
        lastInteractionMs,
        uiState.isPlaying,
        isScrubbing,
        showAudioDialog,
        showAudioSyncOverlay,
        showSubtitleDialog,
        showEnhancePanel
    ) {
        if (showControls && uiState.isPlaying && !isScrubbing && !showAudioDialog && !showAudioSyncOverlay && !showSubtitleDialog && !showEnhancePanel) {
            delay(5000)
            if (System.currentTimeMillis() - lastInteractionMs >= 4900 && !isScrubbing && !showEnhancePanel && !showAudioSyncOverlay) {
                showControls = false
            }
        }
    }

    // Focus management when toggling HUD
    LaunchedEffect(showControls) {
        if (showControls) {
            runCatching { playPauseFocusRequester.requestFocus() }
        } else {
            isProgressBarFocused = false
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    // Periodically save resume position
    LaunchedEffect(session.currentItem.fullUri) {
        while (true) {
            delay(5000)
            val pos = controller.currentPositionMs()
            val dur = controller.currentDurationMs()
            if (dur > 0L && pos > 0L) {
                onSaveProgress(pos, dur)
            }
        }
    }

    // Auto-play next video on end
    LaunchedEffect(uiState.hasEnded) {
        if (uiState.hasEnded) {
            onSaveProgress(controller.currentDurationMs(), controller.currentDurationMs())
            if (settings.autoPlayNext && onPlayNext()) {
                // Next item starts automatically
            } else {
                onExit()
            }
        }
    }

    DisposableEffect(controller) {
        onDispose {
            holdScrubJob?.cancel()
            val pos = controller.currentPositionMs()
            val dur = controller.currentDurationMs()
            if (dur > 0L) onSaveProgress(pos, dur)
            controller.release()
        }
    }

    BackHandler {
        when {
            showMiniGuide -> {
                showMiniGuide = false
                showControls = false
            }
            showAudioSyncOverlay -> {
                showAudioSyncOverlay = false
                showControls = false
            }
            showEnhancePanel -> {
                showEnhancePanel = false
                showControls = false
            }
            showAudioDialog || showSubtitleDialog -> {
                showAudioDialog = false
                showSubtitleDialog = false
                showControls = false
            }
            isScrubbing -> {
                cancelScrub()
                showControls = false
            }
            showControls -> {
                showControls = false
            }
            else -> {
                val pos = controller.currentPositionMs()
                val dur = controller.currentDurationMs()
                if (dur > 0L) onSaveProgress(pos, dur)
                onExit()
            }
        }
    }

    val displayedPosMs = if (isScrubbing) scrubTargetMs else uiState.positionMs
    val rawProgress = if (uiState.durationMs > 0L) {
        (displayedPosMs.toFloat() / uiState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = if (isScrubbing) Spring.StiffnessMediumLow else Spring.StiffnessHigh
        ),
        label = "scrubProgress"
    )

    val originProgress = if (uiState.durationMs > 0L) {
        (scrubOriginMs.toFloat() / uiState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                val code = native.keyCode

                // Handle single-press BACK directly in preview so HUD/overlays ALWAYS dismiss in 1 click!
                if (code == KeyEvent.KEYCODE_BACK && !showAudioDialog && !showSubtitleDialog) {
                    if (native.action == KeyEvent.ACTION_DOWN) {
                        if (native.repeatCount == 0 && (showMiniGuide || showAudioSyncOverlay || showEnhancePanel || isScrubbing || showControls)) {
                            consumedBackDown = true
                            if (showMiniGuide) {
                                showMiniGuide = false
                                showControls = false
                            } else if (showAudioSyncOverlay) {
                                showAudioSyncOverlay = false
                                showControls = false
                            } else if (showEnhancePanel) {
                                showEnhancePanel = false
                                showControls = false
                            } else if (isScrubbing) {
                                cancelScrub()
                                showControls = false
                            } else if (showControls) {
                                showControls = false
                            }
                            return@onPreviewKeyEvent true
                        }
                    } else if (native.action == KeyEvent.ACTION_UP && consumedBackDown) {
                        consumedBackDown = false
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }

                // Quick Menu/Guide button opens IPTV Mini-Guide directly
                if (session.isIptv && session.playlist.size > 1 &&
                    (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_GUIDE) &&
                    native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0
                ) {
                    showControls = false
                    showMiniGuide = !showMiniGuide
                    return@onPreviewKeyEvent true
                }

                if (showMiniGuide) {
                    return@onPreviewKeyEvent false
                }

                // Live Audio Sync Overlay: Left = negative (-50ms), Right = positive (+50ms), auto-plays video!
                if (showAudioSyncOverlay) {
                    if (native.action == KeyEvent.ACTION_DOWN) {
                        when (code) {
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                controller.play()
                                val step = if (native.repeatCount > 6) -100L else -50L
                                controller.adjustAudioDelay(step)
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                controller.play()
                                val step = if (native.repeatCount > 6) +100L else +50L
                                controller.adjustAudioDelay(step)
                                return@onPreviewKeyEvent true
                            }
                        }
                    }
                    return@onPreviewKeyEvent false
                }

                if (showEnhancePanel || showAudioDialog || showSubtitleDialog) {
                    return@onPreviewKeyEvent false
                }

                if (native.action == KeyEvent.ACTION_UP) {
                    if (consumedCenterDown && (
                        code == KeyEvent.KEYCODE_DPAD_CENTER ||
                        code == KeyEvent.KEYCODE_ENTER ||
                        code == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                        code == KeyEvent.KEYCODE_BUTTON_A ||
                        code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    )) {
                        consumedCenterDown = false
                        return@onPreviewKeyEvent true
                    }
                    if (code == KeyEvent.KEYCODE_DPAD_LEFT ||
                        code == KeyEvent.KEYCODE_DPAD_RIGHT ||
                        code == KeyEvent.KEYCODE_MEDIA_REWIND ||
                        code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                    ) {
                        if (activeScrubDir != 0) {
                            stopScrubHold()
                            return@onPreviewKeyEvent true
                        }
                    }
                    return@onPreviewKeyEvent false
                }

                if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false

                when (code) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> {
                        if (native.repeatCount == 0) {
                            consumedCenterDown = true
                            if (isScrubbing) {
                                confirmScrubAndPlay()
                            } else {
                                controller.togglePlayPause()
                                pingControls(true)
                            }
                        }
                        true
                    }

                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        if (native.repeatCount == 0) startScrubHold(-1)
                        true
                    }

                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        if (native.repeatCount == 0) startScrubHold(+1)
                        true
                    }

                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (!showControls || isProgressBarFocused || isScrubbing) {
                            if (native.repeatCount == 0) startScrubHold(-1)
                            true
                        } else {
                            lastInteractionMs = System.currentTimeMillis()
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (!showControls || isProgressBarFocused || isScrubbing) {
                            if (native.repeatCount == 0) startScrubHold(+1)
                            true
                        } else {
                            lastInteractionMs = System.currentTimeMillis()
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER,
                    KeyEvent.KEYCODE_BUTTON_A -> {
                        if (isScrubbing) {
                            if (native.repeatCount == 0) {
                                consumedCenterDown = true
                                confirmScrubAndPlay()
                            }
                            true
                        } else if (!showControls) {
                            if (native.repeatCount == 0) {
                                consumedCenterDown = true
                                controller.togglePlayPause()
                                pingControls(true)
                            }
                            true
                        } else if (isProgressBarFocused) {
                            if (native.repeatCount == 0) {
                                consumedCenterDown = true
                                controller.togglePlayPause()
                                lastInteractionMs = System.currentTimeMillis()
                            }
                            true
                        } else {
                            lastInteractionMs = System.currentTimeMillis()
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (!showControls) {
                            pingControls(true)
                            true
                        } else {
                            lastInteractionMs = System.currentTimeMillis()
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (!showControls) {
                            pingControls(true)
                            true
                        } else {
                            lastInteractionMs = System.currentTimeMillis()
                            false
                        }
                    }

                    else -> false
                }
            }
    ) {
        // Native Hardware-Accelerated LibVLC Video Surface (VLCVideoLayout)
        AndroidView(
            factory = { ctx ->
                VLCVideoLayout(ctx).apply {
                    keepScreenOn = true
                    controller.attachView(this)
                }
            },
            onRelease = { controller.detachView() },
            modifier = Modifier.fillMaxSize()
        )

        // Buffering / Reconnecting indicator (hidden while scrubbing so paused frames stay crystal clear)
        if (uiState.isBuffering && uiState.errorMessage == null && !isScrubbing) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = AvpColors.Primary, strokeWidth = 3.5.dp)
                    val statusText = when {
                        uiState.isReconnecting -> "Reconnecting stream..."
                        uiState.bufferingPercent > 0f && uiState.bufferingPercent < 99f -> "Buffering ${uiState.bufferingPercent.toInt()}%"
                        else -> null
                    }
                    if (statusText != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                    }
                }
            }
        }

        // Error overlay
        uiState.errorMessage?.let { err ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.78f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(err, style = MaterialTheme.typography.titleLarge, color = AvpColors.Danger)
                    Spacer(Modifier.height(16.dp))
                    HudPillButton(icon = Icons.Rounded.PlayArrow, label = "Back to Browser", onClick = onExit)
                }
            }
        }

        // --- Compact Scrub-Only Overlay (when HUD is hidden & user presses Left/Right) ---
        AnimatedVisibility(
            visible = !showControls && isScrubbing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                        )
                    )
                    .padding(horizontal = 42.dp, vertical = 28.dp)
            ) {
                InteractiveScrubBar(
                    animatedProgress = animatedProgress,
                    originProgress = originProgress,
                    displayedPosMs = displayedPosMs,
                    durationMs = uiState.durationMs,
                    deltaMs = scrubTargetMs - scrubOriginMs,
                    isScrubbing = true,
                    isHolding = activeScrubDir != 0,
                    isFocused = true,
                    speedTier = scrubSpeedTier,
                    thumbnail = previewThumb,
                    focusable = false
                )
            }
        }

        // --- Full TV On-Screen Display (HUD) ---
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top multi-stop cinema scrim & title bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.86f),
                                    Color.Black.copy(alpha = 0.42f),
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(horizontal = 36.dp, vertical = 24.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = session.currentItem.name,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (session.playlist.size > 1) {
                            val itemWord = if (session.isIptv) "Channel" else "Video"
                            Text(
                                text = "$itemWord ${session.currentIndex + 1} of ${session.playlist.size}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AvpColors.TextSecondary
                            )
                        }
                        if (session.isIptv) {
                            val epg = epgNowNext[session.currentItem.fullUri]
                            if (epg?.now != null || epg?.next != null) {
                                val epgLine = buildString {
                                    epg.now?.let { append("Now: ${it.title}") }
                                    if (epg.now != null && epg.next != null) append("  •  ")
                                    epg.next?.let { append("Next: ${it.title}") }
                                }
                                Text(
                                    text = epgLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AvpColors.Secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Text(
                        text = "${uiState.scaleMode.label}  •  ${String.format(Locale.US, "%.2gx", uiState.playbackRate)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = AvpColors.Secondary
                    )
                }

                // Bottom multi-stop cinema scrim, interactive scrub bar & TV remote control bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.55f),
                                    Color.Black.copy(alpha = 0.92f)
                                )
                            )
                        )
                        .padding(horizontal = 36.dp, vertical = 24.dp)
                ) {
                    InteractiveScrubBar(
                        animatedProgress = animatedProgress,
                        originProgress = originProgress,
                        displayedPosMs = displayedPosMs,
                        durationMs = uiState.durationMs,
                        deltaMs = if (isScrubbing) scrubTargetMs - scrubOriginMs else 0L,
                        isScrubbing = isScrubbing,
                        isHolding = activeScrubDir != 0,
                        isFocused = isProgressBarFocused,
                        speedTier = scrubSpeedTier,
                        thumbnail = previewThumb,
                        focusable = true,
                        modifier = Modifier
                            .focusRequester(progressBarFocusRequester)
                            .onFocusChanged { isProgressBarFocused = it.isFocused }
                    )

                    Spacer(Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (session.playlist.size > 1) {
                                HudIconButton(
                                    icon = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Previous",
                                    onClick = {
                                        pingControls(true)
                                        onPlayPrevious()
                                    }
                                )
                            }
                            HudIconButton(
                                icon = Icons.Rounded.FastRewind,
                                contentDescription = "Rewind",
                                onClick = {
                                    pingControls(true)
                                    startScrubHold(-1)
                                    stopScrubHold()
                                }
                            )
                            HudIconButton(
                                icon = if (uiState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pause",
                                primary = true,
                                modifier = Modifier.focusRequester(playPauseFocusRequester),
                                onClick = {
                                    if (isScrubbing) {
                                        confirmScrubAndPlay()
                                    } else {
                                        pingControls(true)
                                        controller.togglePlayPause()
                                    }
                                }
                            )
                            HudIconButton(
                                icon = Icons.Rounded.FastForward,
                                contentDescription = "Fast Forward",
                                onClick = {
                                    pingControls(true)
                                    startScrubHold(+1)
                                    stopScrubHold()
                                }
                            )
                            if (session.playlist.size > 1) {
                                HudIconButton(
                                    icon = Icons.Rounded.SkipNext,
                                    contentDescription = "Next",
                                    onClick = {
                                        pingControls(true)
                                        onPlayNext()
                                    }
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (session.isIptv && session.playlist.size > 1) {
                                HudPillButton(
                                    icon = Icons.Rounded.LiveTv,
                                    label = "Guide",
                                    highlighted = showMiniGuide,
                                    onClick = {
                                        showControls = false
                                        showMiniGuide = true
                                    }
                                )
                            }
                            if (session.isIptv && session.previousChannelItem != null) {
                                HudPillButton(
                                    icon = Icons.Rounded.History,
                                    label = "Last Ch",
                                    onClick = {
                                        pingControls(true)
                                        onJumpToLastChannel()
                                    }
                                )
                            }
                            val activeEnhCount = settings.activeEnhancementCount
                            HudPillButton(
                                icon = Icons.Rounded.AutoFixHigh,
                                label = if (activeEnhCount > 0) "Enhance ($activeEnhCount)" else "Enhance",
                                highlighted = activeEnhCount > 0,
                                onClick = {
                                    pingControls(false)
                                    showControls = false
                                    showEnhancePanel = true
                                }
                            )
                            val audioLabel = if (uiState.audioDelayMs != 0L) {
                                val sign = if (uiState.audioDelayMs > 0L) "+" else ""
                                "Audio (${sign}${uiState.audioDelayMs}ms)"
                            } else {
                                "Audio"
                            }
                            HudPillButton(
                                icon = Icons.Rounded.Audiotrack,
                                label = audioLabel,
                                highlighted = uiState.audioDelayMs != 0L,
                                onClick = {
                                    pingControls(true)
                                    showAudioDialog = true
                                }
                            )
                            HudPillButton(
                                icon = Icons.Rounded.Subtitles,
                                label = "Subtitles",
                                onClick = {
                                    pingControls(true)
                                    showSubtitleDialog = true
                                }
                            )
                            HudPillButton(
                                icon = Icons.Rounded.Speed,
                                label = String.format(Locale.US, "%.2gx", uiState.playbackRate),
                                onClick = {
                                    pingControls(true)
                                    controller.cyclePlaybackRate()
                                }
                            )
                            HudPillButton(
                                icon = Icons.Rounded.AspectRatio,
                                label = uiState.scaleMode.label,
                                onClick = {
                                    pingControls(true)
                                    controller.cycleScaleMode()
                                }
                            )
                        }
                    }
                }
            }
        }
        // Live Translucent Audio Sync Overlay (Left = negative ms, Right = positive ms, Back to close)
        AnimatedVisibility(
            visible = showAudioSyncOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 34.dp)
        ) {
            LiveAudioSyncBar(
                audioDelayMs = uiState.audioDelayMs,
                onDecrease = {
                    controller.play()
                    controller.adjustAudioDelay(-50L)
                },
                onIncrease = {
                    controller.play()
                    controller.adjustAudioDelay(+50L)
                }
            )
        }

        // Translucent Left IPTV Mini-Guide Drawer (surf channels without exiting playback)
        AnimatedVisibility(
            visible = showMiniGuide && session.isIptv && session.playlist.size > 1,
            enter = slideInHorizontally(initialOffsetX = { -it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { -it }) + fadeOut(),
            modifier = Modifier.align(Alignment.CenterStart)
        ) {
            IptvMiniGuideDrawer(
                countryTitle = session.parentPath.ifBlank { "Live Channels" },
                playlist = session.playlist,
                currentIndex = session.currentIndex,
                epgNowNext = epgNowNext,
                onSelectChannel = { idx ->
                    showMiniGuide = false
                    onSwitchToPlaylistIndex(idx)
                },
                onClose = {
                    showMiniGuide = false
                    showControls = false
                }
            )
        }

        // Sleek "Up Next" Corner Card during the final 30 seconds of a non-IPTV playlist video
        val nextVideo = if (!session.isIptv && session.currentIndex + 1 < session.playlist.size) {
            session.playlist[session.currentIndex + 1]
        } else null
        val remainingMs = if (uiState.durationMs > 60_000L && uiState.positionMs > 0L) {
            (uiState.durationMs - uiState.positionMs).coerceAtLeast(0L)
        } else -1L
        val showUpNextCard = nextVideo != null &&
            remainingMs in 1_000L..30_000L &&
            !upNextDismissed &&
            !showControls &&
            !isScrubbing &&
            !showEnhancePanel &&
            !showAudioSyncOverlay

        AnimatedVisibility(
            visible = showUpNextCard,
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 36.dp, bottom = 36.dp)
        ) {
            if (nextVideo != null) {
                UpNextCornerCard(
                    nextTitle = nextVideo.name,
                    secondsRemaining = ((remainingMs + 999L) / 1000L).toInt().coerceAtLeast(1),
                    onPlayNow = { onPlayNext() },
                    onDismiss = { upNextDismissed = true }
                )
            }
        }

        // Live Translucent Video Enhancements Side Panel (lets you watch video while toggling!)
        AnimatedVisibility(
            visible = showEnhancePanel,
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            VideoEnhancementsPanel(
                settings = settings,
                videoFps = uiState.videoFps,
                matchedRefreshHz = matchedRefreshHz,
                onCycleSharpening = {
                    val next = SharpeningLevel.entries[(settings.sharpeningLevel.ordinal + 1) % SharpeningLevel.entries.size]
                    onSetSharpening(next)
                },
                onToggleDebanding = { onSetDebanding(!settings.debandingEnabled) },
                onCycleColorPreset = {
                    val next = ColorPreset.entries[(settings.colorPreset.ordinal + 1) % ColorPreset.entries.size]
                    onSetColorPreset(next)
                },
                onCycleDeinterlace = {
                    val next = DeinterlaceMode.entries[(settings.deinterlaceMode.ordinal + 1) % DeinterlaceMode.entries.size]
                    onSetDeinterlace(next)
                },
                onToggleAutoFrameRate = { onSetAutoFrameRate(!settings.autoFrameRateMatch) },
                onResetAll = onResetEnhancements,
                onClose = {
                    showEnhancePanel = false
                    pingControls(true)
                }
            )
        }
    }

    if (showAudioDialog) {
        AudioSettingsDialog(
            tracks = uiState.audioTracks,
            selectedId = uiState.selectedAudioTrackId,
            audioDelayMs = uiState.audioDelayMs,
            onSelectTrack = { id ->
                controller.setAudioTrack(id)
                showAudioDialog = false
                showControls = false
            },
            onOpenLiveSync = {
                showAudioDialog = false
                showControls = false
                showAudioSyncOverlay = true
                controller.play()
            },
            onDismiss = { showAudioDialog = false }
        )
    }

    if (showSubtitleDialog) {
        TrackPickerDialog(
            title = "Subtitles",
            tracks = uiState.subtitleTracks,
            selectedId = uiState.selectedSubtitleTrackId,
            onSelect = { id ->
                controller.setSubtitleTrack(id)
                showSubtitleDialog = false
                pingControls(true)
            },
            onDismiss = { showSubtitleDialog = false }
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun InteractiveScrubBar(
    animatedProgress: Float,
    originProgress: Float,
    displayedPosMs: Long,
    durationMs: Long,
    deltaMs: Long,
    isScrubbing: Boolean,
    isHolding: Boolean,
    isFocused: Boolean,
    speedTier: Int,
    thumbnail: ImageBitmap?,
    focusable: Boolean,
    modifier: Modifier = Modifier
) {
    val barHeight by animateDpAsState(
        targetValue = if (isFocused || isScrubbing) 10.dp else 6.dp,
        label = "barHeight"
    )
    val thumbSize by animateDpAsState(
        targetValue = if (isFocused || isScrubbing) 20.dp else 0.dp,
        label = "thumbSize"
    )
    val density = LocalDensity.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (focusable) Modifier.focusable() else Modifier)
    ) {
        // Floating Preview Window (Live Decoded Frame + Timestamp + Delta + Play Prompt)
        AnimatedVisibility(
            visible = isScrubbing || isFocused,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                val trackWidthPx = constraints.maxWidth.toFloat()
                val cardWidthDp = if (isScrubbing) 224.dp else 184.dp
                val cardWidthPx = with(density) { cardWidthDp.toPx() }
                val rawX = (animatedProgress * trackWidthPx) - (cardWidthPx / 2f)
                val clampedX = rawX.coerceIn(0f, (trackWidthPx - cardWidthPx).coerceAtLeast(0f))

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .offset { IntOffset(clampedX.roundToInt(), 0) }
                        .width(cardWidthDp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AvpColors.SurfaceElevated.copy(alpha = 0.96f))
                        .border(1.5.dp, AvpColors.Primary.copy(alpha = 0.9f), RoundedCornerShape(12.dp))
                        .padding(6.dp)
                ) {
                    if (isScrubbing) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(118.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            if (thumbnail != null) {
                                Image(
                                    bitmap = thumbnail,
                                    contentDescription = "Preview frame",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Movie,
                                    contentDescription = null,
                                    tint = AvpColors.Primary.copy(alpha = 0.6f),
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = FileFormatUtils.formatDuration(displayedPosMs),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        if (isScrubbing && deltaMs != 0L) {
                            val sign = if (deltaMs > 0L) "+" else "-"
                            Text(
                                text = "$sign${FileFormatUtils.formatDuration(abs(deltaMs))}",
                                style = MaterialTheme.typography.labelLarge,
                                color = AvpColors.Secondary
                            )
                        }
                    }

                    when {
                        isScrubbing && isHolding && speedTier >= 2 -> {
                            val speedLabel = when (speedTier) {
                                2 -> "FAST"
                                3 -> "FASTER"
                                else -> "TURBO"
                            }
                            Text(
                                text = if (deltaMs >= 0) "⏩ $speedLabel" else "⏪ $speedLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = AvpColors.FavoriteGold,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        isScrubbing && !isHolding -> {
                            Text(
                                text = "PAUSED  •  Press OK to Play",
                                style = MaterialTheme.typography.labelMedium,
                                color = AvpColors.Secondary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        isFocused && !isScrubbing -> {
                            Text(
                                text = "Hold ◀ / ▶ to scrub fast",
                                style = MaterialTheme.typography.labelMedium,
                                color = AvpColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Timestamp header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = FileFormatUtils.formatDuration(displayedPosMs),
                style = MaterialTheme.typography.labelLarge,
                color = if (isScrubbing) AvpColors.Secondary else Color.White
            )
            Text(
                text = FileFormatUtils.formatDuration(durationMs),
                style = MaterialTheme.typography.labelLarge,
                color = AvpColors.TextSecondary
            )
        }

        Spacer(Modifier.height(8.dp))

        // Smooth scrub track with origin marker + glowing thumb
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            val trackWidthPx = constraints.maxWidth.toFloat()

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (isFocused || isScrubbing) 0.30f else 0.22f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(AvpColors.Primary, AvpColors.Secondary)
                            )
                        )
                )
            }

            if (isScrubbing && durationMs > 0L) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset((originProgress * trackWidthPx).roundToInt(), 0) }
                        .width(3.dp)
                        .height(14.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.7f))
                )
            }

            if (thumbSize > 0.dp) {
                val thumbPx = with(density) { thumbSize.toPx() }
                val thumbOffsetX = ((animatedProgress * trackWidthPx) - (thumbPx / 2f))
                    .coerceIn(0f, (trackWidthPx - thumbPx).coerceAtLeast(0f))
                Box(
                    modifier = Modifier
                        .offset { IntOffset(thumbOffsetX.roundToInt(), 0) }
                        .size(thumbSize)
                        .clip(CircleShape)
                        .background(Color.White)
                        .border(3.dp, AvpColors.Primary, CircleShape)
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HudIconButton(
    icon: ImageVector,
    contentDescription: String,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.12f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) AvpColors.Primary else Color.White.copy(alpha = 0.16f),
            focusedContainerColor = if (primary) AvpColors.PrimaryGlow else AvpColors.Primary,
            contentColor = if (primary) Color(0xFF061124) else Color.White,
            focusedContentColor = Color.White
        ),
        modifier = modifier.size(if (primary) 52.dp else 44.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(if (primary) 28.dp else 22.dp))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HudPillButton(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (highlighted) AvpColors.Secondary.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.14f),
            focusedContainerColor = AvpColors.Primary,
            contentColor = if (highlighted) AvpColors.Secondary else Color.White,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(1.5.dp, Color.White.copy(alpha = 0.7f)))
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun VideoEnhancementsPanel(
    settings: AppSettings,
    videoFps: Float,
    matchedRefreshHz: Float?,
    onCycleSharpening: () -> Unit,
    onToggleDebanding: () -> Unit,
    onCycleColorPreset: () -> Unit,
    onCycleDeinterlace: () -> Unit,
    onToggleAutoFrameRate: () -> Unit,
    onResetAll: () -> Unit,
    onClose: () -> Unit
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(370.dp)
            .background(AvpColors.Background.copy(alpha = 0.88f))
            .border(1.dp, AvpColors.Divider)
            .padding(horizontal = 22.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Video Enhancements",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                Text(
                    text = "GPU-accelerated • Toggle one or multiple",
                    style = MaterialTheme.typography.labelMedium,
                    color = AvpColors.Secondary
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        EnhancementOptionRow(
            title = "Video Sharpening",
            subtitle = "VLC sharpen filter for crisper 720p/1080p detail",
            value = settings.sharpeningLevel.label,
            active = settings.sharpeningLevel != SharpeningLevel.OFF,
            modifier = Modifier.focusRequester(firstFocus),
            onClick = onCycleSharpening
        )

        EnhancementOptionRow(
            title = "Cinema Audio Clarity",
            subtitle = "LibVLC equalizer boosting dialogue & warm bass",
            value = if (settings.debandingEnabled) "ON" else "OFF",
            active = settings.debandingEnabled,
            onClick = onToggleDebanding
        )

        EnhancementOptionRow(
            title = "Color & Contrast",
            subtitle = "VLC hardware-friendly tone, gamma & saturation",
            value = settings.colorPreset.label,
            active = settings.colorPreset != ColorPreset.STANDARD,
            onClick = onCycleColorPreset
        )

        EnhancementOptionRow(
            title = "Hardware Deinterlacing",
            subtitle = "Smooths interlaced 1080i / DVD streams",
            value = settings.deinterlaceMode.label,
            active = settings.deinterlaceMode == DeinterlaceMode.ON,
            onClick = onCycleDeinterlace
        )

        val fpsSubtitle = if (settings.autoFrameRateMatch && matchedRefreshHz != null) {
            "Matched ${String.format(Locale.US, "%.2f", matchedRefreshHz)}Hz (Video ${String.format(Locale.US, "%.2f", videoFps)}fps)"
        } else {
            "Matches TV HDMI Hz to video FPS (zero judder)"
        }
        EnhancementOptionRow(
            title = "Auto Frame-Rate Match",
            subtitle = fpsSubtitle,
            value = if (settings.autoFrameRateMatch) "ON" else "OFF",
            active = settings.autoFrameRateMatch,
            onClick = onToggleAutoFrameRate
        )

        Spacer(Modifier.weight(1f))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = onResetAll,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.SurfaceElevated,
                    focusedContainerColor = AvpColors.Danger,
                    contentColor = AvpColors.TextPrimary,
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reset All", style = MaterialTheme.typography.labelLarge)
                }
            }

            Surface(
                onClick = onClose,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.Primary,
                    focusedContainerColor = AvpColors.PrimaryGlow,
                    contentColor = Color(0xFF061124),
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.weight(1f)
            ) {
                Box(modifier = Modifier.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    Text("Done", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun EnhancementOptionRow(
    title: String,
    subtitle: String,
    value: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (active) AvpColors.SurfaceElevated else AvpColors.Surface.copy(alpha = 0.8f),
            focusedContainerColor = AvpColors.SurfaceFocused,
            contentColor = Color.White,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (active) Border(BorderStroke(1.dp, AvpColors.Secondary.copy(alpha = 0.55f))) else Border.None,
            focusedBorder = Border(BorderStroke(2.dp, AvpColors.Primary))
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = AvpColors.TextSecondary,
                    maxLines = 2
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = if (active) AvpColors.Secondary else AvpColors.TextMuted
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun LiveAudioSyncBar(
    audioDelayMs: Long,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    val barFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { barFocus.requestFocus() }
    }

    val valueText = when {
        audioDelayMs > 0L -> "+$audioDelayMs ms"
        else -> "$audioDelayMs ms"
    }
    val subtitleText = when {
        audioDelayMs == 0L -> "Synced  •  Use ◀ (−) / ▶ (+) arrows while watching  •  Press Back when done"
        audioDelayMs > 0L -> "Audio Delayed  •  Use ◀ (−) / ▶ (+) arrows while watching  •  Press Back when done"
        else -> "Audio Advanced  •  Use ◀ (−) / ▶ (+) arrows while watching  •  Press Back when done"
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .width(620.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(AvpColors.Background.copy(alpha = 0.86f))
            .border(1.5.dp, AvpColors.Primary.copy(alpha = 0.85f), RoundedCornerShape(18.dp))
            .focusRequester(barFocus)
            .focusable()
            .padding(horizontal = 24.dp, vertical = 18.dp)
    ) {
        Text(
            text = "Live Audio Sync",
            style = MaterialTheme.typography.titleMedium,
            color = AvpColors.TextSecondary
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Surface(
                onClick = onDecrease,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.SurfaceElevated,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = Color.White,
                    focusedContentColor = Color.White
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Advance audio (-)", modifier = Modifier.size(26.dp))
                    Text("− 50ms", style = MaterialTheme.typography.titleMedium)
                }
            }

            Text(
                text = valueText,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = if (audioDelayMs == 0L) AvpColors.Secondary else AvpColors.FavoriteGold
            )

            Surface(
                onClick = onIncrease,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.SurfaceElevated,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = Color.White,
                    focusedContentColor = Color.White
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("+ 50ms", style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Delay audio (+)", modifier = Modifier.size(26.dp))
                }
            }
        }

        Text(
            text = subtitleText,
            style = MaterialTheme.typography.labelMedium,
            color = AvpColors.TextSecondary
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AudioSettingsDialog(
    tracks: List<TrackOption>,
    selectedId: Int,
    audioDelayMs: Long,
    onSelectTrack: (Int) -> Unit,
    onOpenLiveSync: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Audio", style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)

            // Launch live translucent arrow-based Audio Sync overlay
            Surface(
                onClick = onOpenLiveSync,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.Surface,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = AvpColors.TextPrimary,
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Audio Sync (Live Adjust)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Use ◀ (−) / ▶ (+) arrows while video plays",
                            style = MaterialTheme.typography.labelMedium,
                            color = AvpColors.TextSecondary
                        )
                    }
                    val syncText = when {
                        audioDelayMs > 0L -> "+$audioDelayMs ms"
                        else -> "$audioDelayMs ms"
                    }
                    Text(
                        text = syncText,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (audioDelayMs == 0L) AvpColors.Secondary else AvpColors.FavoriteGold
                    )
                }
            }

            // --- Audio Tracks ---
            Text("AUDIO TRACKS", style = MaterialTheme.typography.labelMedium, color = AvpColors.TextMuted)
            if (tracks.isEmpty()) {
                Text("No audio tracks available", style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tracks, key = { it.id }) { track ->
                        val isSelected = track.id == selectedId
                        Surface(
                            onClick = { onSelectTrack(track.id) },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = if (isSelected) AvpColors.Primary.copy(alpha = 0.25f) else AvpColors.Surface,
                                focusedContainerColor = AvpColors.Primary,
                                contentColor = AvpColors.TextPrimary,
                                focusedContentColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(track.name, style = MaterialTheme.typography.titleMedium)
                                if (isSelected) {
                                    Text("ACTIVE", style = MaterialTheme.typography.labelMedium, color = AvpColors.Secondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TrackPickerDialog(
    title: String,
    tracks: List<TrackOption>,
    selectedId: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(420.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary)
            if (tracks.isEmpty()) {
                Text("No tracks available", style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tracks, key = { it.id }) { track ->
                        val isSelected = track.id == selectedId
                        Surface(
                            onClick = { onSelect(track.id) },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = if (isSelected) AvpColors.Primary.copy(alpha = 0.25f) else AvpColors.Surface,
                                focusedContainerColor = AvpColors.Primary,
                                contentColor = AvpColors.TextPrimary,
                                focusedContentColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(track.name, style = MaterialTheme.typography.titleMedium)
                                if (isSelected) {
                                    Text("ACTIVE", style = MaterialTheme.typography.labelMedium, color = AvpColors.Secondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun IptvMiniGuideDrawer(
    countryTitle: String,
    playlist: List<com.avp.tv.data.model.NetworkFileItem>,
    currentIndex: Int,
    epgNowNext: Map<String, ChannelNowNext>,
    onSelectChannel: (Int) -> Unit,
    onClose: () -> Unit
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 2).coerceAtLeast(0))
    val activeFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(50)
        runCatching { activeFocusRequester.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(360.dp)
            .background(Color(0xE60B0F1A))
            .border(BorderStroke(1.dp, AvpColors.Divider.copy(alpha = 0.6f)))
            .padding(horizontal = 18.dp, vertical = 22.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = countryTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${playlist.size} channels  •  Back to close",
                    style = MaterialTheme.typography.bodySmall,
                    color = AvpColors.TextSecondary
                )
            }
            Surface(
                onClick = onClose,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.SurfaceElevated,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = AvpColors.TextPrimary,
                    focusedContentColor = Color.White
                )
            ) {
                Text("Close", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
            }
        }

        Spacer(Modifier.height(14.dp))

        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f)
        ) {
            itemsIndexed(playlist, key = { idx, item -> "${idx}_${item.fullUri}" }) { idx, item ->
                val isCurrent = idx == currentIndex
                val nowTitle = epgNowNext[item.fullUri]?.now?.title
                Surface(
                    onClick = { onSelectChannel(idx) },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isCurrent) AvpColors.Primary.copy(alpha = 0.28f) else AvpColors.Surface.copy(alpha = 0.72f),
                        focusedContainerColor = AvpColors.Primary,
                        contentColor = Color.White,
                        focusedContentColor = Color.White
                    ),
                    border = ClickableSurfaceDefaults.border(
                        focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(10.dp))
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (isCurrent) Modifier.focusRequester(activeFocusRequester) else Modifier)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isCurrent) {
                                Text(
                                    text = "LIVE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AvpColors.Secondary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        if (!nowTitle.isNullOrBlank()) {
                            Text(
                                text = "Now: $nowTitle",
                                style = MaterialTheme.typography.bodySmall,
                                color = AvpColors.TextSecondary,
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

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun UpNextCornerCard(
    nextTitle: String,
    secondsRemaining: Int,
    onPlayNow: () -> Unit,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(340.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xEB101524))
            .border(BorderStroke(1.5.dp, AvpColors.Primary.copy(alpha = 0.7f)), RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "UP NEXT IN ${secondsRemaining}s",
            style = MaterialTheme.typography.labelMedium,
            color = AvpColors.Secondary,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = nextTitle,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = onPlayNow,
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
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Play Now", style = MaterialTheme.typography.labelLarge)
                }
            }
            Surface(
                onClick = onDismiss,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = AvpColors.SurfaceElevated,
                    focusedContainerColor = AvpColors.Surface,
                    contentColor = AvpColors.TextSecondary,
                    focusedContentColor = Color.White
                )
            ) {
                Text(
                    text = "Dismiss",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
        }
    }
}
