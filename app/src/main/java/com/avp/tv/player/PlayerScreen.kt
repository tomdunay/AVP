package com.avp.tv.player

import com.avp.tv.i18n.str
import com.avp.tv.R
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.AudioManager
import android.util.LruCache
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.input.pointer.pointerInput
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
import com.avp.tv.ui.theme.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.ui.PlaybackSession
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import org.videolan.libvlc.util.VLCVideoLayout
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PlayerScreen(
    session: PlaybackSession,
    settings: AppSettings,
    isPipMode: Boolean = false,
    onEnterPip: () -> Unit = {},
    onExitPip: () -> Unit = {},
    onPipDrag: (dx: Float, dy: Float) -> Unit = { _, _ -> },
    onPipDragEnd: (totalDx: Float, totalDy: Float) -> Unit = { _, _ -> },
    onSaveProgress: (positionMs: Long, durationMs: Long) -> Unit,
    onPlayNext: () -> Boolean,
    onPlayPrevious: () -> Boolean,
    onJumpToLastChannel: () -> Boolean = { false },
    onReportDeadIptvChannel: (String) -> Unit = {},
    isLocked: Boolean = false,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val hasTouchscreen = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    }
    val isTabletOrPhone = remember(context) {
        val pm = context.packageManager
        pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) &&
            !pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    var volumeSwipeVisible by remember { mutableStateOf(false) }
    var volumeOsdToken by remember { mutableIntStateOf(0) }
    var volumePercent by remember { mutableIntStateOf(50) }
    var isVolumeMuted by remember { mutableStateOf(false) }
    var preMuteVolumePct by remember { mutableIntStateOf(50) }
    val volumeTracker = remember {
        object {
            var lastAppliedHwVol = -1
        }
    }

    // Keep one stable VlcPlayerController instance for the lifetime of PlayerScreen
    // so toggling enhancements NEVER destroys the player or detaches VLCVideoLayout!
    val controller = remember { VlcPlayerController(context, settings) }
    val uiState by controller.uiState.collectAsState()
    var upNextDismissed by remember(session.currentItem.fullUri) { mutableStateOf(false) }

    val isIptvStream = session.isIptv || (session.server == null && (
        session.currentItem.fullUri.startsWith("http://", ignoreCase = true) ||
            session.currentItem.fullUri.startsWith("https://", ignoreCase = true) ||
            session.currentItem.fullUri.startsWith("rtsp://", ignoreCase = true) ||
            session.currentItem.fullUri.startsWith("rtmp://", ignoreCase = true)
        ))

    var autoDetectCompletedUri by remember { mutableStateOf<String?>(null) }
    var autoDetectRetryToken by remember { mutableIntStateOf(0) }

    fun readEffectiveVolumePercent(): Int {
        val am = audioManager ?: return volumePercent
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curHwVol = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
        if (volumeTracker.lastAppliedHwVol != -1 && curHwVol != volumeTracker.lastAppliedHwVol) {
            controller.setVlcVolumePercent(100)
            isVolumeMuted = (curHwVol == 0)
        }
        volumeTracker.lastAppliedHwVol = curHwVol
        val curVlcPct = controller.currentVlcVolumePercent().coerceIn(0, 100)
        return ((curHwVol.toFloat() / maxVol.toFloat()) * curVlcPct.toFloat()).roundToInt().coerceIn(0, 100)
    }

    fun applyVolumePercent(targetPct: Int) {
        val am = audioManager ?: return
        val clamped = targetPct.coerceIn(0, 100)
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        if (clamped == 0) {
            if (volumeTracker.lastAppliedHwVol != 0) {
                runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0) }
                volumeTracker.lastAppliedHwVol = 0
            }
            controller.setVlcVolumePercent(0)
        } else {
            val hwStep = ceil((clamped / 100f) * maxVol).toInt().coerceIn(1, maxVol)
            if (hwStep != volumeTracker.lastAppliedHwVol) {
                runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, hwStep, 0) }
                volumeTracker.lastAppliedHwVol = hwStep
            }
            val hwPct = (hwStep.toFloat() / maxVol.toFloat()) * 100f
            val vlcSubPct = ((clamped.toFloat() / hwPct) * 100f).roundToInt().coerceIn(1, 100)
            controller.setVlcVolumePercent(vlcSubPct)
        }
        volumePercent = clamped
    }

    LaunchedEffect(volumeOsdToken, isVolumeMuted) {
        if (volumeSwipeVisible && !isVolumeMuted) {
            delay(1200)
            volumeSwipeVisible = false
        }
    }

    // Auto-flag dead IPTV streams when LibVLC reports a playback error for the active URI
    LaunchedEffect(uiState.errorUri, session.isIptv) {
        val failedUri = uiState.errorUri
        if (session.isIptv && !failedUri.isNullOrBlank()) {
            onReportDeadIptvChannel(failedUri)
        }
    }

    // Apply enhancement & ABR setting changes live to the active controller without recreating it
    LaunchedEffect(
        settings.sharpeningLevel,
        settings.debandingEnabled,
        settings.colorPreset,
        settings.deinterlaceMode,
        settings.autoLowerBitrate
    ) {
        controller.updateEnhancements(settings)
    }

    // Auto Frame-Rate Matching (HDMI Display.Mode switching): reset to default during PiP or casting
    LaunchedEffect(settings.autoFrameRateMatch, uiState.videoFps, isPipMode, uiState.activeCastDeviceName) {
        if (settings.autoFrameRateMatch && uiState.videoFps > 10f && !isPipMode && uiState.activeCastDeviceName == null) {
            FrameRateMatcher.applyForVideoFps(activity, uiState.videoFps)
        } else {
            FrameRateMatcher.resetToDefault(activity)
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
    var showCastDialog by remember { mutableStateOf(false) }
    var isProgressBarFocused by remember { mutableStateOf(false) }

    // Discover Chromecast devices lazily only while the Cast picker dialog is open
    LaunchedEffect(showCastDialog) {
        if (showCastDialog) {
            controller.startCastDiscovery()
        } else {
            controller.stopCastDiscovery()
        }
    }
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
            val start = controller.currentPositionMs()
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

        val uri = session.currentItem.fullUri
        autoDetectCompletedUri = null
        if (isIptvStream) {
            val (savedMode, detectedMode) = withContext(Dispatchers.IO) {
                IptvAspectCache.get(context, uri) to IptvAspectCache.getDetected(context, uri)
            }
            if (savedMode != null) {
                // The user picked this mode by hand for this channel
                controller.setScaleMode(savedMode)
                autoDetectCompletedUri = uri
            } else {
                controller.setScaleMode(AspectScaleMode.AUTO)
                if (detectedMode != null) {
                    // Stay in Auto, reuse last detection — skip Stage 2 completely!
                    controller.applyAutoDetectedScale(detectedMode, null)
                    autoDetectCompletedUri = uri
                }
            }
        } else {
            // Non-IPTV videos always start fresh in Auto mode (never persisted per file)
            controller.setScaleMode(AspectScaleMode.AUTO)
        }

        controller.currentIsIptv = isIptvStream
        controller.playMedia(
            uriString = uri,
            sidecarSubtitles = session.sidecarSubtitles,
            startPositionMs = session.startPositionMs
        )
        if (!isPipMode) {
            pingControls(true)
        }
    }

    // Two-stage Auto Aspect Ratio detection:
    // Stage 1: Check stream metadata Display Aspect Ratio (instant, 0 CPU).
    // Stage 2: If metadata says ~16:9, sample 3 tiny 160x90 frames via PixelCopy to detect
    //          burned-in black bars (letterbox / pillarbox / windowbox) and crop cleanly.
    // For IPTV streams only, persists the detected result per channel URL so returning skips Stage 2.
    LaunchedEffect(
        session.currentItem.fullUri,
        uiState.activeMediaUri,
        uiState.isPlaying,
        uiState.isBuffering,
        uiState.scaleMode,
        uiState.videoAspectRatio,
        isPipMode,
        uiState.activeCastDeviceName,
        autoDetectRetryToken
    ) {
        val uri = session.currentItem.fullUri
        if (uiState.activeMediaUri != uri) return@LaunchedEffect
        if (uiState.scaleMode != AspectScaleMode.AUTO) return@LaunchedEffect
        if (autoDetectCompletedUri == uri) return@LaunchedEffect
        if (!uiState.isPlaying || uiState.isBuffering || isPipMode || uiState.activeCastDeviceName != null) {
            return@LaunchedEffect
        }

        // Stage 1: Stream metadata Display Aspect Ratio
        val dar = uiState.videoAspectRatio
        if (dar > 0f && (dar < 1.55f || dar > 1.90f)) {
            val label = if (dar < 1.55f) "4:3" else str(R.string.scale_wide)
            controller.applyAutoDetectedScale(AspectScaleMode.BEST_FIT, label)
            autoDetectCompletedUri = uri
            if (isIptvStream) {
                withContext(Dispatchers.IO) { IptvAspectCache.putDetected(context, uri, AspectScaleMode.BEST_FIT) }
            }
            return@LaunchedEffect
        }

        // Stage 2: Fallback PixelCopy burned-in black bar detection (only runs once ~1.8s after play starts)
        delay(1800L)
        if (!isActive || uiState.scaleMode != AspectScaleMode.AUTO || autoDetectCompletedUri == uri) return@LaunchedEffect

        val reusablePixels = IntArray(160 * 90)
        suspend fun runSamplePass(): Pair<Int, Int> {
            var cropVotes = 0
            var validSamples = 0
            repeat(3) { idx ->
                if (idx > 0) delay(500L)
                if (!isActive || uiState.scaleMode != AspectScaleMode.AUTO) return cropVotes to validSamples
                val bmp = suspendCancellableCoroutine<Bitmap?> { cont ->
                    controller.captureAnalysisBitmap { captured ->
                        if (cont.isActive) cont.resume(captured) else captured?.recycle()
                    }
                } ?: return@repeat
                val verdict = try {
                    withContext(Dispatchers.Default) { analyzeFrameBlackBars(bmp, reusablePixels) }
                } finally {
                    bmp.recycle()
                }
                when (verdict) {
                    BarVerdict.CROP_TO_FIT -> {
                        validSamples++
                        cropVotes++
                    }
                    BarVerdict.FULL_FRAME -> {
                        validSamples++
                    }
                    BarVerdict.TOO_DARK -> {
                        // Ignore solid-black fade-in frames
                    }
                }
            }
            return cropVotes to validSamples
        }

        var (cropVotes, validSamples) = runSamplePass()
        // If all 3 initial samples were solid-black intro fade, try one more pass 2.5s later
        if (validSamples == 0 && isActive && uiState.scaleMode == AspectScaleMode.AUTO) {
            delay(2500L)
            if (isActive && uiState.scaleMode == AspectScaleMode.AUTO) {
                val second = runSamplePass()
                cropVotes = second.first
                validSamples = second.second
            }
        }

        if (!isActive || uiState.scaleMode != AspectScaleMode.AUTO) return@LaunchedEffect
        val detectedMode = if (validSamples > 0 && cropVotes >= 2) {
            controller.applyAutoDetectedScale(AspectScaleMode.FIT_SCREEN, str(R.string.scale_fit))
            AspectScaleMode.FIT_SCREEN
        } else {
            controller.applyAutoDetectedScale(AspectScaleMode.BEST_FIT, null)
            AspectScaleMode.BEST_FIT
        }
        autoDetectCompletedUri = uri
        if (isIptvStream && validSamples > 0) {
            withContext(Dispatchers.IO) { IptvAspectCache.putDetected(context, uri, detectedMode) }
        }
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
        showCastDialog
    ) {
        if (showControls && uiState.isPlaying && !isScrubbing && !showAudioDialog && !showAudioSyncOverlay && !showSubtitleDialog && !showCastDialog) {
            delay(5000)
            if (System.currentTimeMillis() - lastInteractionMs >= 4900 && !isScrubbing && !showAudioSyncOverlay) {
                showControls = false
            }
        }
    }

    // Focus management when toggling HUD:
    // Keep focus on root container so NO button is highlighted/selected by default;
    // pressing Left/Right/Down immediately enters the HUD button row on the very first try!
    var isRootFocused by remember { mutableStateOf(false) }

    LaunchedEffect(showControls, isPipMode, isLocked) {
        if (isPipMode || isLocked) return@LaunchedEffect
        if (showControls && hasTouchscreen) {
            volumePercent = readEffectiveVolumePercent()
        }
        isProgressBarFocused = false
        delay(30)
        runCatching { rootFocusRequester.requestFocus() }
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

    // Pause (files) or stop (live IPTV) when AVP leaves the screen, e.g. Home on a Fire TV remote.
    // While password-locked, keep playback backgrounded until the user unlocks the app.
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentIsLocked by rememberUpdatedState(isLocked)
    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    val dur = controller.currentDurationMs()
                    if (dur > 0L) onSaveProgress(controller.currentPositionMs(), dur)
                    controller.onAppBackgrounded()
                }
                Lifecycle.Event.ON_START -> {
                    if (!currentIsLocked) {
                        controller.onAppForegrounded()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(isLocked) {
        if (!isLocked) {
            controller.onAppForegrounded()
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

    LaunchedEffect(isPipMode) {
        if (isPipMode) {
            showControls = false
            showAudioSyncOverlay = false
            showAudioDialog = false
            showSubtitleDialog = false
            showCastDialog = false
            isScrubbing = false
        } else {
            delay(50)
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    BackHandler(enabled = !isPipMode && !isLocked) {
        when {
            showAudioSyncOverlay -> {
                showAudioSyncOverlay = false
                showControls = false
            }
            showAudioDialog || showSubtitleDialog || showCastDialog -> {
                showAudioDialog = false
                showSubtitleDialog = false
                showCastDialog = false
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

    val originProgress = if (uiState.durationMs > 0L) {
        (scrubOriginMs.toFloat() / uiState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val currentOnPipDrag by rememberUpdatedState(onPipDrag)
    val currentOnPipDragEnd by rememberUpdatedState(onPipDragEnd)
    val pipDragModifier = if (isPipMode && hasTouchscreen) {
        Modifier.pointerInput(Unit) {
            var totalDx = 0f
            var totalDy = 0f
            detectDragGestures(
                onDragStart = {
                    totalDx = 0f
                    totalDy = 0f
                },
                onDragEnd = {
                    currentOnPipDragEnd(totalDx, totalDy)
                },
                onDragCancel = {
                    currentOnPipDragEnd(totalDx, totalDy)
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    totalDx += dragAmount.x
                    totalDy += dragAmount.y
                    currentOnPipDrag(dragAmount.x, dragAmount.y)
                }
            )
        }
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .then(
                if (isPipMode) {
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF0B0F1A))
                        .border(BorderStroke(2.dp, AvpColors.Primary), RoundedCornerShape(14.dp))
                        .then(pipDragModifier)
                } else {
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                }
            )
    ) {
        if (isPipMode) {
            Surface(
                onClick = onExitPip,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = Color(0xFF131A2C),
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = Color.White,
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PictureInPictureAlt,
                        contentDescription = str(R.string.cd_expand),
                        tint = AvpColors.Secondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = session.currentItem.name,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = str(R.string.menu_expand),
                        style = MaterialTheme.typography.labelSmall,
                        color = AvpColors.TextSecondary
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black)
                .then(
                    if (!isPipMode && !isLocked) {
                        Modifier
                            .focusRequester(rootFocusRequester)
                            .onFocusChanged { isRootFocused = it.isFocused }
                            .focusable()
                            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                val code = native.keyCode

                // Sync VLC software mute/volume whenever hardware volume buttons are pressed
                if (native.action == KeyEvent.ACTION_UP && (
                        code == KeyEvent.KEYCODE_VOLUME_UP ||
                            code == KeyEvent.KEYCODE_VOLUME_DOWN ||
                            code == KeyEvent.KEYCODE_VOLUME_MUTE
                        )
                ) {
                    volumePercent = readEffectiveVolumePercent()
                }

                // Handle single-press BACK directly in preview so HUD/overlays ALWAYS dismiss in 1 click!
                if (code == KeyEvent.KEYCODE_BACK && !showAudioDialog && !showSubtitleDialog && !showCastDialog) {
                    if (native.action == KeyEvent.ACTION_DOWN) {
                        if (native.repeatCount == 0 && uiState.errorMessage == null && (showAudioSyncOverlay || isScrubbing || showControls)) {
                            consumedBackDown = true
                            if (showAudioSyncOverlay) {
                                showAudioSyncOverlay = false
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

                if (showAudioDialog || showSubtitleDialog || showCastDialog) {
                    return@onPreviewKeyEvent false
                }

                if (native.action == KeyEvent.ACTION_UP) {
                    if (consumedCenterDown && (
                        code == KeyEvent.KEYCODE_DPAD_CENTER ||
                        code == KeyEvent.KEYCODE_ENTER ||
                        code == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                        code == KeyEvent.KEYCODE_BUTTON_A ||
                        code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
                        code == KeyEvent.KEYCODE_SPACE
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
                        } else if (isRootFocused) {
                            lastInteractionMs = System.currentTimeMillis()
                            runCatching { playPauseFocusRequester.requestFocus() }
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
                        } else if (isRootFocused) {
                            lastInteractionMs = System.currentTimeMillis()
                            runCatching { playPauseFocusRequester.requestFocus() }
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
                        } else if (isRootFocused) {
                            lastInteractionMs = System.currentTimeMillis()
                            runCatching { playPauseFocusRequester.requestFocus() }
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
                        } else if (isRootFocused) {
                            lastInteractionMs = System.currentTimeMillis()
                            runCatching { progressBarFocusRequester.requestFocus() }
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
                        } else if (isProgressBarFocused || isRootFocused) {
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

                    else -> false
                }
            }
                    } else {
                        Modifier
                    }
                )
        ) {
        // Native Hardware-Accelerated LibVLC Video Surface (VLCVideoLayout).
        // A fresh surface per player: the controller swaps players on every channel change, and the
        // previous player's decoder holds the old surface until it has finished closing its stream.
        val playerGeneration by controller.playerGeneration.collectAsState()
        if (!isLocked) {
            key(playerGeneration) {
                if (VideoLayoutBoundary.needed && activity != null) {
                    // Android 8.1 and older: LibVLC's view lives in the window, outside Compose
                    WindowVideoHost(activity, controller, isPipMode)
                } else {
                    AndroidView(
                        factory = { ctx ->
                            VLCVideoLayout(ctx).apply {
                                keepScreenOn = true
                                controller.attachView(this)
                            }
                        },
                        update = { layout ->
                            applySurfaceOverlayMode(layout, isPipMode)
                        },
                        onRelease = { layout -> controller.detachView(layout) },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // Touch layer over native VLC surface (tablet/touchscreen):
        // - Tap toggles HUD (or expands PiP), double-tap toggles play/pause
        // - Right side (rightmost 35%): swipe up/down adjusts media volume
        // - Left/center: swipe down while maximized enters Picture-in-Picture mode
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (hasTouchscreen && !isLocked) {
                        Modifier
                            .pointerInput(isPipMode) {
                                detectTapGestures(
                                    onTap = {
                                        if (isPipMode) {
                                            onExitPip()
                                        } else if (showAudioSyncOverlay) {
                                            showAudioSyncOverlay = false
                                        } else if (isScrubbing) {
                                            confirmScrubAndPlay()
                                        } else if (showControls) {
                                            showControls = false
                                        } else {
                                            pingControls(true)
                                        }
                                    },
                                    onDoubleTap = {
                                        if (!isPipMode && !showAudioSyncOverlay) {
                                            controller.togglePlayPause()
                                            pingControls(true)
                                        }
                                    }
                                )
                            }
                            .pointerInput(isPipMode) {
                                if (isPipMode) {
                                    var totalDx = 0f
                                    var totalDy = 0f
                                    detectDragGestures(
                                        onDragStart = {
                                            totalDx = 0f
                                            totalDy = 0f
                                        },
                                        onDragEnd = {
                                            currentOnPipDragEnd(totalDx, totalDy)
                                        },
                                        onDragCancel = {
                                            currentOnPipDragEnd(totalDx, totalDy)
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            totalDx += dragAmount.x
                                            totalDy += dragAmount.y
                                            currentOnPipDrag(dragAmount.x, dragAmount.y)
                                        }
                                    )
                                } else {
                                    val pipThresholdPx = 72.dp.toPx()
                                    val topEdgeGuardPx = 36.dp.toPx()
                                    var totalDragY = 0f
                                    var ignoreGesture = false
                                    var isVolumeGesture = false
                                    var triggeredPip = false
                                    var startPct = 50f
                                    var lastAppliedPct = -1
                                    detectVerticalDragGestures(
                                        onDragStart = { startOffset ->
                                            totalDragY = 0f
                                            triggeredPip = false
                                            // Ignore drags starting at the very top bezel (Android notification shade)
                                            ignoreGesture = startOffset.y < topEdgeGuardPx ||
                                                showAudioDialog || showSubtitleDialog || showCastDialog || showAudioSyncOverlay
                                            isVolumeGesture = !ignoreGesture &&
                                                audioManager != null &&
                                                size.width > 0 &&
                                                startOffset.x >= size.width * 0.65f
                                            if (isVolumeGesture) {
                                                val effectivePct = readEffectiveVolumePercent()
                                                startPct = effectivePct.toFloat()
                                                lastAppliedPct = effectivePct
                                                volumePercent = effectivePct
                                            }
                                        },
                                        onVerticalDrag = { change, dragAmount ->
                                            if (ignoreGesture || triggeredPip) return@detectVerticalDragGestures
                                            totalDragY += dragAmount
                                            if (isVolumeGesture && audioManager != null) {
                                                change.consume()
                                                // Full vertical swipe across ~70% of screen height maps smoothly 0% <-> 100% in 1% steps
                                                val rangePx = (size.height * 0.70f).coerceAtLeast(240f)
                                                val targetPct = (startPct + (-totalDragY / rangePx) * 100f).roundToInt().coerceIn(0, 100)
                                                if (targetPct != lastAppliedPct) {
                                                    applyVolumePercent(targetPct)
                                                    lastAppliedPct = targetPct
                                                }
                                                if (targetPct > 0 && isVolumeMuted) {
                                                    isVolumeMuted = false
                                                }
                                                volumeSwipeVisible = true
                                                volumeOsdToken++
                                            } else if (totalDragY >= pipThresholdPx) {
                                                triggeredPip = true
                                                if (isScrubbing) cancelScrub()
                                                showControls = false
                                                onEnterPip()
                                            }
                                        }
                                    )
                                }
                            }
                    } else {
                        Modifier
                    }
                )
        )

        // Active Chromecast banner (video renders on the remote Chromecast TV)
        uiState.activeCastDeviceName?.let { castName ->
            if (!isPipMode && uiState.errorMessage == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CastConnected,
                            contentDescription = str(R.string.casting),
                            tint = AvpColors.Secondary,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = str(R.string.casting_to, castName),
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White
                        )
                        Text(
                            text = session.currentItem.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AvpColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Buffering / Reconnecting indicator (hidden while scrubbing so paused frames stay crystal clear)
        if (uiState.isBuffering && uiState.errorMessage == null && !isScrubbing) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = AvpColors.Primary, strokeWidth = 3.5.dp)
                    val statusText = when {
                        uiState.isReconnecting -> str(R.string.reconnecting_stream)
                        uiState.bufferingPercent > 0f && uiState.bufferingPercent < 99f -> str(R.string.buffering_pct, uiState.bufferingPercent.toInt())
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
                    HudPillButton(icon = Icons.Rounded.PlayArrow, label = str(R.string.back_to_browser), onClick = onExit)
                }
            }
        }

        // --- Compact Scrub-Only Overlay (when HUD is hidden & user presses Left/Right) ---
        androidx.compose.animation.AnimatedVisibility(
            visible = !isPipMode && !showControls && isScrubbing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ScrubOverlayScrimBrush)
                    .padding(horizontal = 42.dp, vertical = 28.dp)
            ) {
                InteractiveScrubBar(
                    positionFlow = controller.positionMs,
                    scrubTargetMs = scrubTargetMs,
                    originProgress = originProgress,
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
        androidx.compose.animation.AnimatedVisibility(
            visible = !isPipMode && !isLocked && showControls && uiState.errorMessage == null,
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
                        .background(HudTopScrimBrush)
                        .padding(horizontal = 36.dp, vertical = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Touch-friendly Back button (non-focusable so TV D-pad navigation stays unchanged)
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .pointerInput(Unit) {
                                detectTapGestures {
                                    val pos = controller.currentPositionMs()
                                    val dur = controller.currentDurationMs()
                                    if (dur > 0L) onSaveProgress(pos, dur)
                                    onExit()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = str(R.string.cd_back),
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = session.currentItem.name,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (session.playlist.size > 1) {
                            Text(
                                text = if (session.isIptv) str(R.string.channel_x_of_y, session.currentIndex + 1, session.playlist.size) else str(R.string.video_x_of_y, session.currentIndex + 1, session.playlist.size),
                                style = MaterialTheme.typography.bodyMedium,
                                color = AvpColors.TextSecondary
                            )
                        }
                    }

                    val rateText = remember(uiState.playbackRate) {
                        String.format(Locale.US, "%.2gx", uiState.playbackRate)
                    }
                    val statusText = buildString {
                        append(uiState.scaleMode.label)
                        uiState.activeBitrateCapLabel?.let { append("  •  ").append(it) }
                        append("  •  ").append(rateText)
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelLarge,
                        color = AvpColors.Secondary
                    )
                }

                // Bottom multi-stop cinema scrim, interactive scrub bar & TV remote control bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(HudBottomScrimBrush)
                        .padding(horizontal = 36.dp, vertical = 24.dp)
                ) {
                    InteractiveScrubBar(
                        positionFlow = controller.positionMs,
                        scrubTargetMs = scrubTargetMs,
                        originProgress = originProgress,
                        durationMs = uiState.durationMs,
                        deltaMs = if (isScrubbing) scrubTargetMs - scrubOriginMs else 0L,
                        isScrubbing = isScrubbing,
                        isHolding = activeScrubDir != 0,
                        isFocused = isProgressBarFocused,
                        speedTier = scrubSpeedTier,
                        thumbnail = previewThumb,
                        focusable = true,
                        onSeekToFraction = { fraction ->
                            if (uiState.durationMs > 0L) {
                                val targetMs = (fraction.coerceIn(0f, 1f) * uiState.durationMs).toLong()
                                if (isScrubbing) {
                                    holdScrubJob?.cancel()
                                    activeScrubDir = 0
                                    isScrubbing = false
                                    previewThumb = null
                                }
                                controller.seekTo(targetMs)
                                lastInteractionMs = System.currentTimeMillis()
                            }
                        },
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
                                    contentDescription = str(R.string.cd_previous),
                                    onClick = {
                                        pingControls(true)
                                        onPlayPrevious()
                                    }
                                )
                            }
                            HudIconButton(
                                icon = Icons.Rounded.FastRewind,
                                contentDescription = str(R.string.cd_rewind),
                                onClick = {
                                    pingControls(true)
                                    if (isScrubbing) cancelScrub()
                                    controller.seekBy(-baseSkipMs)
                                }
                            )
                            HudIconButton(
                                icon = if (uiState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = str(R.string.cd_play_pause),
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
                                contentDescription = str(R.string.cd_fast_forward),
                                onClick = {
                                    pingControls(true)
                                    if (isScrubbing) cancelScrub()
                                    controller.seekBy(baseSkipMs)
                                }
                            )
                            if (session.playlist.size > 1) {
                                HudIconButton(
                                    icon = Icons.Rounded.SkipNext,
                                    contentDescription = str(R.string.cd_next),
                                    onClick = {
                                        pingControls(true)
                                        onPlayNext()
                                    }
                                )
                            }
                        }

                        Spacer(Modifier.width(12.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState())
                        ) {
                            if (session.isIptv && session.previousChannelItem != null) {
                                HudPillButton(
                                    icon = Icons.Rounded.History,
                                    label = str(R.string.last_channel),
                                    onClick = {
                                        pingControls(true)
                                        onJumpToLastChannel()
                                    }
                                )
                            }
                            if (isTabletOrPhone) {
                                HudPillButton(
                                    icon = if (uiState.activeCastDeviceName != null) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                                    label = uiState.activeCastDeviceName?.let { str(R.string.cast_to_name, it) } ?: str(R.string.cast),
                                    highlighted = uiState.activeCastDeviceName != null,
                                    onClick = {
                                        pingControls(true)
                                        showCastDialog = true
                                    }
                                )
                            }
                            HudPillButton(
                                icon = Icons.Rounded.PictureInPictureAlt,
                                label = "PiP",
                                onClick = {
                                    showControls = false
                                    onEnterPip()
                                }
                            )
                            if (!isIptvStream) {
                                val audioLabel = if (uiState.audioDelayMs != 0L) {
                                    val sign = if (uiState.audioDelayMs > 0L) "+" else ""
                                    str(R.string.audio_with_delay, sign, uiState.audioDelayMs)
                                } else {
                                    str(R.string.audio)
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
                                    label = str(R.string.subtitles),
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
                            }
                            val aspectLabel = if (uiState.scaleMode == AspectScaleMode.AUTO && uiState.autoDetectedScaleLabel != null) {
                                str(R.string.scale_auto_detected, uiState.autoDetectedScaleLabel.orEmpty())
                            } else {
                                uiState.scaleMode.label
                            }
                            HudPillButton(
                                icon = Icons.Rounded.AspectRatio,
                                label = aspectLabel,
                                onClick = {
                                    pingControls(true)
                                    val next = controller.cycleScaleMode()
                                    val uri = session.currentItem.fullUri
                                    if (isIptvStream) {
                                        if (next == AspectScaleMode.AUTO) {
                                            autoDetectCompletedUri = null
                                            autoDetectRetryToken++
                                            scope.launch(Dispatchers.IO) { IptvAspectCache.remove(context, uri) }
                                        } else {
                                            autoDetectCompletedUri = uri
                                            scope.launch(Dispatchers.IO) { IptvAspectCache.put(context, uri, next) }
                                        }
                                    } else if (next == AspectScaleMode.AUTO) {
                                        autoDetectCompletedUri = null
                                        autoDetectRetryToken++
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
        // Tablet right-side vertical volume control:
        // Shows with the HUD, during volume swipe, and stays on screen while muted until unmuted.
        // Tapping the speaker icon toggles Mute / Unmute (restoring exact pre-mute volume).
        androidx.compose.animation.AnimatedVisibility(
            visible = hasTouchscreen && !isPipMode && (showControls || volumeSwipeVisible || isVolumeMuted),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 28.dp)
        ) {
            val volPct = if (isVolumeMuted) 0 else volumePercent.coerceIn(0, 100)
            val volFrac = volPct / 100f
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(AvpColors.SurfaceElevated.copy(alpha = 0.92f))
                    .border(
                        1.dp,
                        if (isVolumeMuted) AvpColors.Danger.copy(alpha = 0.7f) else AvpColors.Divider,
                        RoundedCornerShape(18.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(
                            if (isVolumeMuted) AvpColors.Danger.copy(alpha = 0.25f)
                            else Color.White.copy(alpha = 0.12f)
                        )
                        .pointerInput(Unit) {
                            detectTapGestures {
                                lastInteractionMs = System.currentTimeMillis()
                                if (isVolumeMuted || volumePercent == 0) {
                                    val restore = preMuteVolumePct.coerceIn(1, 100)
                                    isVolumeMuted = false
                                    applyVolumePercent(restore)
                                    volumeSwipeVisible = true
                                    volumeOsdToken++
                                } else {
                                    preMuteVolumePct = volumePercent.coerceIn(1, 100)
                                    isVolumeMuted = true
                                    applyVolumePercent(0)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isVolumeMuted || volPct == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = if (isVolumeMuted) str(R.string.cd_unmute) else str(R.string.cd_mute),
                        tint = if (isVolumeMuted) AvpColors.Danger else AvpColors.Primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .width(8.dp)
                        .height(130.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(volFrac)
                            .clip(CircleShape)
                            .background(
                                Brush.verticalGradient(
                                    listOf(AvpColors.Secondary, AvpColors.Primary)
                                )
                            )
                    )
                }
                Text(
                    text = if (isVolumeMuted) str(R.string.cd_mute) else "$volPct%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isVolumeMuted) AvpColors.Danger else Color.White
                )
            }
        }

        // Live Translucent Audio Sync Overlay (Left = negative ms, Right = positive ms, Back to close)
        androidx.compose.animation.AnimatedVisibility(
            visible = !isPipMode && showAudioSyncOverlay,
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
        // Isolated in its own composable so positionMs ticks NEVER recompose PlayerScreen!
        val nextVideo = if (!session.isIptv && session.currentIndex + 1 < session.playlist.size) {
            session.playlist[session.currentIndex + 1]
        } else null
        if (!isPipMode && nextVideo != null && uiState.durationMs > 60_000L && !upNextDismissed && !showControls && !isScrubbing && !showAudioSyncOverlay) {
            UpNextOverlaySlot(
                positionFlow = controller.positionMs,
                durationMs = uiState.durationMs,
                nextTitle = nextVideo.name,
                onPlayNow = { onPlayNext() },
                onDismiss = { upNextDismissed = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 36.dp, bottom = 36.dp)
            )
        }
        }
    }

    if (!isPipMode && showAudioDialog) {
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

    if (!isPipMode && showSubtitleDialog) {
        TrackPickerDialog(
            title = str(R.string.subtitles),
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

    if (!isPipMode && showCastDialog) {
        val castDevices by controller.castDevices.collectAsState()
        val isScanningCast by controller.isScanningCast.collectAsState()
        CastPickerDialog(
            devices = castDevices,
            activeDeviceName = uiState.activeCastDeviceName,
            isScanning = isScanningCast,
            onSelectDevice = { deviceId ->
                controller.selectCastDevice(deviceId)
                showCastDialog = false
                pingControls(true)
            },
            onDismiss = { showCastDialog = false }
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CastPickerDialog(
    devices: List<CastDeviceOption>,
    activeDeviceName: String?,
    isScanning: Boolean,
    onSelectDevice: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(440.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .border(1.dp, AvpColors.Divider, RoundedCornerShape(18.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cast,
                        contentDescription = null,
                        tint = AvpColors.Secondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = str(R.string.cast_to_device),
                        style = MaterialTheme.typography.headlineSmall,
                        color = AvpColors.TextPrimary
                    )
                }
                if (isScanning) {
                    CircularProgressIndicator(
                        color = AvpColors.Primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Local playback option
            val isLocal = activeDeviceName == null
            Surface(
                onClick = { onSelectDevice(null) },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (isLocal) AvpColors.Primary.copy(alpha = 0.22f) else AvpColors.Surface,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tv,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = str(R.string.this_device_local),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    if (isLocal) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = str(R.string.cd_selected),
                            tint = AvpColors.Secondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (devices.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isScanning) str(R.string.searching_chromecast) else str(R.string.no_chromecast_found),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AvpColors.TextSecondary
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(devices, key = { it.id }) { dev ->
                        val isSelected = activeDeviceName == dev.name
                        Surface(
                            onClick = { onSelectDevice(dev.id) },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = if (isSelected) AvpColors.Secondary.copy(alpha = 0.25f) else AvpColors.Surface,
                                focusedContainerColor = AvpColors.Primary,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = if (isSelected) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                                    contentDescription = null,
                                    tint = if (isSelected) AvpColors.Secondary else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = dev.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = str(R.string.cd_connected),
                                        tint = AvpColors.Secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpNextOverlaySlot(
    positionFlow: StateFlow<Long>,
    durationMs: Long,
    nextTitle: String,
    onPlayNow: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Only emit when secondsRemaining actually changes (0 recompositions until final 30s, then 1Hz)
    val secondsRemaining by remember(positionFlow, durationMs) {
        positionFlow.map { pos ->
            val rem = if (pos > 0L) (durationMs - pos).coerceAtLeast(0L) else -1L
            if (rem in 1_000L..30_000L) ((rem + 999L) / 1000L).toInt().coerceAtLeast(1) else null
        }.distinctUntilChanged()
    }.collectAsState(initial = null)
    val show = secondsRemaining != null
    androidx.compose.animation.AnimatedVisibility(
        visible = show,
        enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
        exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
        modifier = modifier
    ) {
        UpNextCornerCard(
            nextTitle = nextTitle,
            secondsRemaining = secondsRemaining ?: 1,
            onPlayNow = onPlayNow,
            onDismiss = onDismiss
        )
    }
}

private val ScrubFillBrush = Brush.horizontalGradient(listOf(AvpColors.Primary, AvpColors.Secondary))
private val ScrubOverlayScrimBrush = Brush.verticalGradient(
    listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
)
private val HudTopScrimBrush = Brush.verticalGradient(
    listOf(Color.Black.copy(alpha = 0.86f), Color.Black.copy(alpha = 0.42f), Color.Transparent)
)
private val HudBottomScrimBrush = Brush.verticalGradient(
    listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.92f))
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun InteractiveScrubBar(
    positionFlow: StateFlow<Long>,
    scrubTargetMs: Long,
    originProgress: Float,
    durationMs: Long,
    deltaMs: Long,
    isScrubbing: Boolean,
    isHolding: Boolean,
    isFocused: Boolean,
    speedTier: Int,
    thumbnail: ImageBitmap?,
    focusable: Boolean,
    onSeekToFraction: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val livePositionMs by positionFlow.collectAsState()
    val displayedPosMs = if (isScrubbing) scrubTargetMs else livePositionMs
    val rawProgress = if (durationMs > 0L) {
        (displayedPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    // Keep animatedProgress as State<Float> so draw/offset lambdas read it without 60fps recomposition!
    val animatedProgressState = animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = if (isScrubbing) Spring.StiffnessMediumLow else Spring.StiffnessHigh
        ),
        label = "scrubProgress"
    )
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

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .offset {
                            val rawX = (animatedProgressState.value * trackWidthPx) - (cardWidthPx / 2f)
                            val clampedX = rawX.coerceIn(0f, (trackWidthPx - cardWidthPx).coerceAtLeast(0f))
                            IntOffset(clampedX.roundToInt(), 0)
                        }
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
                                    contentDescription = str(R.string.cd_preview_frame),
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
                                2 -> str(R.string.seek_fast)
                                3 -> str(R.string.seek_faster)
                                else -> str(R.string.seek_turbo)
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
                                text = str(R.string.paused_press_ok),
                                style = MaterialTheme.typography.labelMedium,
                                color = AvpColors.Secondary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        isFocused && !isScrubbing -> {
                            Text(
                                text = str(R.string.hold_to_scrub),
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

        // Smooth scrub track with origin marker + glowing thumb (tap or drag to seek on tablets)
        val currentOnSeek by rememberUpdatedState(onSeekToFraction)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .then(
                    if (onSeekToFraction != null && durationMs > 0L) {
                        Modifier
                            .pointerInput(durationMs) {
                                detectTapGestures { offset ->
                                    if (size.width > 0) {
                                        currentOnSeek?.invoke((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                                    }
                                }
                            }
                            .pointerInput(durationMs) {
                                detectHorizontalDragGestures { change, _ ->
                                    change.consume()
                                    if (size.width > 0) {
                                        currentOnSeek?.invoke((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                                    }
                                }
                            }
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.CenterStart
        ) {
            val trackWidthPx = constraints.maxWidth.toFloat()

            val trackColor = Color.White.copy(alpha = if (isFocused || isScrubbing) 0.30f else 0.22f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .clip(CircleShape)
                    .drawBehind {
                        drawRect(color = trackColor)
                        val fillWidth = size.width * animatedProgressState.value.coerceIn(0f, 1f)
                        if (fillWidth > 0f) {
                            drawRoundRect(
                                brush = ScrubFillBrush,
                                size = androidx.compose.ui.geometry.Size(fillWidth, size.height),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
                            )
                        }
                    }
            )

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
                Box(
                    modifier = Modifier
                        .offset {
                            val thumbOffsetX = ((animatedProgressState.value * trackWidthPx) - (thumbPx / 2f))
                                .coerceIn(0f, (trackWidthPx - thumbPx).coerceAtLeast(0f))
                            IntOffset(thumbOffsetX.roundToInt(), 0)
                        }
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
        ),
        modifier = Modifier.height(40.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false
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
        audioDelayMs == 0L -> str(R.string.audio_synced_hint)
        audioDelayMs > 0L -> str(R.string.audio_delayed_hint)
        else -> str(R.string.audio_advanced_hint)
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
            text = str(R.string.live_audio_sync),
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
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = str(R.string.cd_advance_audio), modifier = Modifier.size(26.dp))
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
                    Icon(Icons.Rounded.ChevronRight, contentDescription = str(R.string.cd_delay_audio), modifier = Modifier.size(26.dp))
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
            Text(str(R.string.audio), style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)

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
                        Text(str(R.string.audio_sync_live), style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = str(R.string.audio_sync_live_hint),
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
            Text(str(R.string.audio_tracks), style = MaterialTheme.typography.labelMedium, color = AvpColors.TextMuted)
            if (tracks.isEmpty()) {
                Text(str(R.string.no_audio_tracks), style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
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
                                    Text(str(R.string.badge_active), style = MaterialTheme.typography.labelMedium, color = AvpColors.Secondary)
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
                Text(str(R.string.no_tracks), style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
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
                                    Text(str(R.string.badge_active), style = MaterialTheme.typography.labelMedium, color = AvpColors.Secondary)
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
            text = str(R.string.up_next_in, secondsRemaining),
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
                    Text(str(R.string.play_now), style = MaterialTheme.typography.labelLarge)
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
                    text = str(R.string.action_dismiss),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
        }
    }
}

/**
 * Android 8.1 and older: shows LibVLC's video view as a plain window view behind the Compose
 * content instead of inside an AndroidView. LibVLC resizes its views from inside the layout pass;
 * inside Compose 1.7 on Android 7 that stalls the window's drawing for good, both when the player
 * opens and when it closes (frozen controls, IPTV video never sized, app hangs on Back).
 *
 * The view follows this placeholder's bounds (full screen, or the mini player in its corner), and
 * the placeholder clears its pixels so the video shows through, as a SurfaceView inside Compose does.
 */
@Composable
private fun WindowVideoHost(activity: Activity, controller: VlcPlayerController, isPipMode: Boolean) {
    val host = remember {
        VideoLayoutBoundary(activity).apply {
            keepScreenOn = true
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
    }
    DisposableEffect(host) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        // Index 0: behind the ComposeView
        root.addView(host, 0, android.widget.FrameLayout.LayoutParams(0, 0))
        controller.attachView(host.videoLayout)
        onDispose {
            controller.detachView(host.videoLayout)
            root.removeView(host)
        }
    }
    LaunchedEffect(host, isPipMode) { applySurfaceOverlayMode(host, isPipMode) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                val bounds = coords.boundsInRoot()
                val lp = host.layoutParams ?: return@onGloballyPositioned
                val w = bounds.width.roundToInt()
                val h = bounds.height.roundToInt()
                if (lp.width != w || lp.height != h) {
                    lp.width = w
                    lp.height = h
                    host.layoutParams = lp
                }
                host.translationX = bounds.left
                host.translationY = bounds.top
            }
            .drawBehind { drawRect(Color.Transparent, blendMode = BlendMode.Clear) }
    )
}

private fun applySurfaceOverlayMode(view: View, mediaOverlay: Boolean) {
    // Only adjust the video SurfaceView; never touch LibVLC's surface_subtitles which must stay
    // above surface_video (setZOrderMediaOverlay(true)) so subtitles aren't obscured behind video.
    val videoSurface = view.findViewById<View>(org.videolan.R.id.surface_video) as? SurfaceView
    if (videoSurface != null) {
        videoSurface.setZOrderMediaOverlay(mediaOverlay)
        videoSurface.setZOrderOnTop(false)
    }
}

private enum class BarVerdict {
    TOO_DARK,
    CROP_TO_FIT,
    FULL_FRAME
}

/**
 * Fast (<1ms) Stage 2 pixel analysis on a 160x90 frame to detect burned-in black bars
 * (letterboxed, pillarboxed, or windowboxed) while ignoring dark/fade-in scenes.
 */
private fun analyzeFrameBlackBars(bitmap: Bitmap, reusableBuffer: IntArray? = null): BarVerdict {
    val w = bitmap.width
    val h = bitmap.height
    if (w < 32 || h < 32) return BarVerdict.TOO_DARK

    val needed = w * h
    val pixels = if (reusableBuffer != null && reusableBuffer.size >= needed) reusableBuffer else IntArray(needed)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

    fun luma(px: Int): Int {
        val r = (px shr 16) and 0xFF
        val g = (px shr 8) and 0xFF
        val b = px and 0xFF
        return (77 * r + 150 * g + 29 * b) shr 8
    }

    // Verify center 50% of the frame has real visual content (avoid false crops on black fades)
    var centerSum = 0L
    var centerCount = 0
    val cx0 = w / 4
    val cx1 = (w * 3) / 4
    val cy0 = h / 4
    val cy1 = (h * 3) / 4
    for (y in cy0 until cy1 step 2) {
        val rowOff = y * w
        for (x in cx0 until cx1 step 2) {
            centerSum += luma(pixels[rowOff + x])
            centerCount++
        }
    }
    if (centerCount == 0 || (centerSum / centerCount) < 16L) {
        return BarVerdict.TOO_DARK
    }

    val blackThreshold = 18
    fun isBlackRow(y: Int): Boolean {
        val rowOff = y * w
        var nonBlack = 0
        val maxAllowed = (w * 0.05f).toInt().coerceAtLeast(1)
        for (x in 0 until w) {
            if (luma(pixels[rowOff + x]) > blackThreshold) {
                nonBlack++
                if (nonBlack > maxAllowed) return false
            }
        }
        return true
    }

    fun isBlackCol(x: Int): Boolean {
        var nonBlack = 0
        val maxAllowed = (h * 0.05f).toInt().coerceAtLeast(1)
        for (y in 0 until h) {
            if (luma(pixels[y * w + x]) > blackThreshold) {
                nonBlack++
                if (nonBlack > maxAllowed) return false
            }
        }
        return true
    }

    var top = 0
    while (top < h / 3 && isBlackRow(top)) top++
    var bottom = 0
    while (bottom < h / 3 && isBlackRow(h - 1 - bottom)) bottom++

    var left = 0
    while (left < w / 3 && isBlackCol(left)) left++
    var right = 0
    while (right < w / 3 && isBlackCol(w - 1 - right)) right++

    val topFrac = top.toFloat() / h.toFloat()
    val bottomFrac = bottom.toFloat() / h.toFloat()
    val leftFrac = left.toFloat() / w.toFloat()
    val rightFrac = right.toFloat() / w.toFloat()

    val symmetricVert = topFrac >= 0.08f && bottomFrac >= 0.08f && abs(topFrac - bottomFrac) <= 0.05f
    val symmetricHoriz = leftFrac >= 0.10f && rightFrac >= 0.10f && abs(leftFrac - rightFrac) <= 0.05f
    val windowBoxed = topFrac >= 0.07f && bottomFrac >= 0.07f && leftFrac >= 0.07f && rightFrac >= 0.07f

    return if (windowBoxed || symmetricVert || symmetricHoriz) {
        BarVerdict.CROP_TO_FIT
    } else {
        BarVerdict.FULL_FRAME
    }
}
