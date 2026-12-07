package com.avp.tv.player

import android.app.Activity
import android.util.LruCache
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Subtitles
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import com.avp.tv.data.model.ColorPreset
import com.avp.tv.data.model.DeinterlaceMode
import com.avp.tv.data.model.SharpeningLevel
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.ui.PlaybackSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.abs

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PlayerScreen(
    session: PlaybackSession,
    settings: AppSettings,
    onSaveProgress: (positionMs: Long, durationMs: Long) -> Unit,
    onPlayNext: () -> Boolean,
    onPlayPrevious: () -> Boolean,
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
                        if (native.repeatCount == 0 && (showAudioSyncOverlay || showEnhancePanel || isScrubbing || showControls)) {
                            consumedBackDown = true
                            if (showAudioSyncOverlay) {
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
            PlayerBufferingIndicator(uiState)
        }

        // Error overlay
        uiState.errorMessage?.let { err ->
            PlayerErrorOverlay(message = err, onExit = onExit)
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
                PlayerHudTitleBar(
                    session = session,
                    uiState = uiState,
                    modifier = Modifier.align(Alignment.TopCenter)
                )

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

                    PlayerHudControlBar(
                        session = session,
                        uiState = uiState,
                        settings = settings,
                        playPauseModifier = Modifier.focusRequester(playPauseFocusRequester),
                        onPrevious = {
                            pingControls(true)
                            onPlayPrevious()
                        },
                        onRewind = {
                            pingControls(true)
                            startScrubHold(-1)
                            stopScrubHold()
                        },
                        onPlayPause = {
                            if (isScrubbing) {
                                confirmScrubAndPlay()
                            } else {
                                pingControls(true)
                                controller.togglePlayPause()
                            }
                        },
                        onFastForward = {
                            pingControls(true)
                            startScrubHold(+1)
                            stopScrubHold()
                        },
                        onNext = {
                            pingControls(true)
                            onPlayNext()
                        },
                        onLastChannel = {
                            pingControls(true)
                            onJumpToLastChannel()
                        },
                        onEnhance = {
                            pingControls(false)
                            showControls = false
                            showEnhancePanel = true
                        },
                        onAudio = {
                            pingControls(true)
                            showAudioDialog = true
                        },
                        onSubtitles = {
                            pingControls(true)
                            showSubtitleDialog = true
                        },
                        onCycleSpeed = {
                            pingControls(true)
                            controller.cyclePlaybackRate()
                        },
                        onCycleAspect = {
                            pingControls(true)
                            controller.cycleScaleMode()
                        }
                    )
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
