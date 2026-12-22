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
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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
import androidx.compose.material.icons.rounded.Info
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
    channelNumbers: Map<String, Int> = emptyMap(),
    onTuneChannel: (index: Int) -> Boolean = { false },
    onReportDeadIptvChannel: (String) -> Unit = {},
    isLocked: Boolean = false,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    onController: ((VlcPlayerController) -> Unit)? = null
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val hasTouchscreen = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    }
    val isTabletOrPhone = remember(context) {
        hasTouchscreen && !context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }
    // Use the display size, so a narrow floating window still gets tablet gestures.
    val tabletSeek = remember(context) {
        isTabletOrPhone && if (android.os.Build.VERSION.SDK_INT >= 30 && activity != null) {
            val bounds = activity.windowManager.maximumWindowMetrics.bounds
            minOf(bounds.width(), bounds.height()) >= 600 * context.resources.displayMetrics.density
        } else {
            context.applicationContext.resources.configuration.smallestScreenWidthDp >= 600
        }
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
    LaunchedEffect(controller) { onController?.invoke(controller) }
    // The percentage changes many times a second while buffering. Only BufferingLabel reads it,
    // so those changes do not recompose the whole player.
    val liveState = controller.uiState.collectAsState()
    val uiState by remember(controller) { derivedStateOf { liveState.value.copy(bufferingPercent = 0f) } }
    var upNextDismissed by remember(session.currentItem.fullUri) { mutableStateOf(false) }
    var isUpNextVisible by remember(session.currentItem.fullUri) { mutableStateOf(false) }
    val retryFocusRequester = remember { FocusRequester() }
    val cancelReconnectFocusRequester = remember { FocusRequester() }
    var showStallHelp by remember { mutableStateOf(false) }
    var reconnectWasActive by remember { mutableStateOf(false) }

    val isIptvStream = session.isIptv || (session.server == null && FileFormatUtils.isStreamUri(session.currentItem.fullUri))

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
        val (hwStep, vlcSubPct) = if (clamped == 0) {
            0 to 0
        } else {
            val step = ceil((clamped / 100f) * maxVol).toInt().coerceIn(1, maxVol)
            val hwPct = (step.toFloat() / maxVol.toFloat()) * 100f
            step to ((clamped.toFloat() / hwPct) * 100f).roundToInt().coerceIn(1, 100)
        }
        if (hwStep != volumeTracker.lastAppliedHwVol) {
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, hwStep, 0) }
            volumeTracker.lastAppliedHwVol = hwStep
        }
        controller.setVlcVolumePercent(vlcSubPct)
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
    // A retry briefly clears FPS. Keep one HDMI mode through adaptive changes on this channel.
    val mediaUri = session.currentItem.fullUri
    var matchedStream by remember(activity, mediaUri) { mutableStateOf(false) }
    LaunchedEffect(activity, mediaUri, uiState.activeMediaUri, settings.autoFrameRateMatch,
        uiState.videoFps, isPipMode, uiState.activeCastDeviceName, isIptvStream) {
        if (settings.autoFrameRateMatch && !isPipMode && uiState.activeCastDeviceName == null) {
            if (uiState.activeMediaUri != mediaUri || (isIptvStream && matchedStream)) return@LaunchedEffect
            if (uiState.videoFps > 10f) {
                FrameRateMatcher.applyForVideoFps(activity, uiState.videoFps)
                matchedStream = isIptvStream
            } else {
                FrameRateMatcher.resetToDefault(activity)
            }
        } else {
            matchedStream = false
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

    val hud = remember { PlaybackHud() }
    val surf = remember { ChannelSurf(scope) }
    var arrivedBySurfing by remember { mutableStateOf(false) }
    androidx.compose.runtime.SideEffect {
        surf.playlist = session.playlist
        surf.current = session.currentIndex
        surf.numbers = channelNumbers
        surf.tune = onTuneChannel
    }
    val lastSurfRepeat = remember { longArrayOf(0L) }
    fun surfBy(delta: Int, repeatCount: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        if (repeatCount > 0 && now - lastSurfRepeat[0] < ChannelSurf.REPEAT_MS) return
        lastSurfRepeat[0] = now
        hud.showControls = false
        surf.step(delta)
    }

    // Discover Chromecast devices lazily only while the Cast picker dialog is open
    LaunchedEffect(hud.showCastDialog) {
        if (hud.showCastDialog) {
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
        hud.lastInteractionMs = System.currentTimeMillis()
        if (show) hud.showControls = true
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

    fun stopScrubJobs(cancelAutoResume: Boolean = true) {
        holdScrubJob?.cancel()
        if (cancelAutoResume) autoResumeScrubJob?.cancel()
        activeScrubDir = 0
        scrubSpeedTier = 1
    }

    fun confirmScrubAndPlay() {
        stopScrubJobs()
        if (isScrubbing) {
            val target = clampPos(scrubTargetMs)
            if (abs(target - lastDecodedSeekMs) > 500L) {
                controller.seekTo(target)
            }
            isScrubbing = false
            controller.play()
            hud.showControls = false
            hud.lastInteractionMs = System.currentTimeMillis()
        }
    }

    fun cancelScrub() {
        stopScrubJobs()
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
        hud.lastInteractionMs = System.currentTimeMillis()
        val dur = uiState.durationMs

        if (!isScrubbing) {
            // Pause immediately on scrub start (do NOT stop!)
            startedScrubWithHudHidden = !hud.showControls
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
                hud.lastInteractionMs = System.currentTimeMillis()
                delay(tickMs)
            }
        }
    }

    fun stopScrubHold() {
        stopScrubJobs(cancelAutoResume = false)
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

    // A stalled HLS segment can leave VLC in Playing with no Buffering event.
    LaunchedEffect(session.currentItem.fullUri, session.isIptv, uiState.isPlaying,
        uiState.isBuffering, uiState.activeCastDeviceName) {
        if (!session.isIptv || !uiState.isPlaying || uiState.isBuffering ||
            uiState.activeCastDeviceName != null) return@LaunchedEffect
        val progress = LiveProgress()
        while (isActive) {
            delay(5000)
            controller.samplePlayback { sample ->
                if (isActive && progress.frozen(android.os.SystemClock.elapsedRealtime(),
                        controller.currentPositionMs(), sample.displayed)) {
                    controller.recoverFrozenChannel()
                }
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
        // After surfing, the banner already names the channel. Keep the controls hidden and the focus
        // on the video so the next Left/Right changes channel again.
        val surfed = surf.consumeTuned(uri)
        arrivedBySurfing = surfed
        if (!isPipMode) {
            if (surfed) runCatching { rootFocusRequester.requestFocus() } else pingControls(true)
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
        hud.showControls,
        hud.lastInteractionMs,
        uiState.isPlaying,
        isScrubbing,
        hud.showAudioDialog,
        hud.showAudioSyncOverlay,
        hud.showSubtitleDialog,
        hud.showCastDialog
    ) {
        if (hud.showControls && uiState.isPlaying && !isScrubbing && !hud.showAudioDialog && !hud.showAudioSyncOverlay && !hud.showSubtitleDialog && !hud.showCastDialog) {
            delay(5000)
            // Any newer interaction cancels this effect and restarts its delay.
            hud.showControls = false
        }
    }

    val intro = rememberIntro(session, controller, settings, uiState,
        enabled = !isIptvStream && !isLocked && uiState.activeCastDeviceName == null)
    val introEnd = introButtonTarget(intro, controller, uiState.durationMs, settings.learnIntros)
    val showIntro = introEnd != null && !isPipMode && !hud.showControls && !hud.showTools && !isScrubbing &&
        !hud.showAudioSyncOverlay && !isUpNextVisible && uiState.isPlaying && !uiState.isBuffering
    fun skipOpening() {
        if (introEnd != null && controller.currentPositionMs() < introEnd) {
            controller.seekTo(introEnd)
            intro?.dismissed = true
        }
    }

    // Focus management when toggling HUD:
    // Keep focus on root container so NO button is highlighted/selected by default;
    // pressing Left/Right/Down immediately enters the HUD button row on the very first try!
    var isRootFocused by remember { mutableStateOf(false) }

    LaunchedEffect(hud.showControls, isPipMode, isLocked) {
        if (isPipMode || isLocked) return@LaunchedEffect
        if (hud.showControls && hasTouchscreen) {
            volumePercent = readEffectiveVolumePercent()
        }
        hud.isProgressBarFocused = false
        delay(30)
        if (!isUpNextVisible) {
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(isUpNextVisible, isPipMode, isLocked) {
        if (!isUpNextVisible && !isPipMode && !isLocked) {
            delay(30)
            if (!isUpNextVisible) runCatching { rootFocusRequester.requestFocus() }
        }
    }

    fun saveCurrentProgress() {
        val pos = controller.currentPositionMs()
        val dur = controller.currentDurationMs()
        if (dur > 0L) onSaveProgress(pos, dur)
    }

    fun dismissTopOverlay(): Boolean = when {
        surf.cancel() -> true
        showIntro -> {
            intro?.dismissed = true
            true
        }
        hud.showAudioSyncOverlay -> {
            hud.showAudioSyncOverlay = false
            hud.showControls = false
            true
        }
        isScrubbing -> {
            cancelScrub()
            hud.showControls = false
            true
        }
        hud.showControls -> {
            hud.showControls = false
            true
        }
        isUpNextVisible -> {
            upNextDismissed = true
            true
        }
        else -> false
    }

    val exitOnTimer by rememberUpdatedState {
        saveCurrentProgress()
        onExit()
    }
    LaunchedEffect(hud.sleepDeadline) {
        if (hud.sleepDeadline > 0) {
            delay((hud.sleepDeadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            hud.sleepDeadline = 0
            exitOnTimer()
        }
    }

    // Periodically save resume position
    LaunchedEffect(session.currentItem.fullUri) {
        var savedPosition = -1L
        while (true) {
            delay(5000)
            val pos = controller.currentPositionMs()
            val dur = controller.currentDurationMs()
            if (dur > 0L && pos > 0L && pos != savedPosition) {
                savedPosition = pos
                onSaveProgress(pos, dur)
            }
        }
    }

    // Keep a picture of the video for its Home tile.
    LaunchedEffect(mediaUri) {
        if (isIptvStream) return@LaunchedEffect
        delay(20_000)
        while (true) {
            val state = controller.uiState.value
            var saved = false
            if (state.isPlaying && !state.isBuffering && state.durationMs > 0 && state.activeMediaUri == mediaUri &&
                state.activeCastDeviceName == null) {
                val picture = kotlinx.coroutines.suspendCancellableCoroutine<android.graphics.Bitmap?> { result ->
                    controller.captureTilePicture { if (result.isActive) result.resumeWith(Result.success(it)) }
                }
                if (picture != null) saved = withContext(Dispatchers.IO) {
                    runCatching {
                        com.avp.tv.ui.browser.VideoFrames.isUseful(picture).also { useful ->
                            if (useful) com.avp.tv.ui.browser.VideoFrames.save(context, mediaUri, picture)
                        }
                    }.getOrDefault(false).also { picture.recycle() }
                }
            }
            delay(if (saved) 180_000 else 8_000)
        }
    }

    // A click and VLC's end event can arrive in the same frame.
    var advancing by remember(mediaUri) { mutableStateOf(false) }
    fun playUpNext() {
        if (advancing || uiState.activeMediaUri != mediaUri) return
        advancing = true
        saveCurrentProgress()
        if (!onPlayNext()) advancing = false
    }

    // Auto-play next video on end
    LaunchedEffect(uiState.hasEnded) {
        if (uiState.hasEnded && !advancing && uiState.activeMediaUri == mediaUri) {
            advancing = true
            onSaveProgress(controller.currentDurationMs(), controller.currentDurationMs())
            if (!settings.autoPlayNext || upNextDismissed || !onPlayNext()) onExit()
        }
    }

    // A stream that buffers forever must not trap the user: surface Retry/Back after a while.
    LaunchedEffect(uiState.isBuffering, uiState.isReconnecting, uiState.errorMessage) {
        if (uiState.isBuffering && uiState.errorMessage == null) {
            showStallHelp = false
            delay(if (uiState.isReconnecting) 20_000L else 15_000L)
            if (uiState.isBuffering && uiState.errorMessage == null) showStallHelp = true
        } else {
            showStallHelp = false
        }
    }

    LaunchedEffect(showStallHelp, uiState.errorMessage) {
        // While surfing, leave the focus on the video so Left/Right can move past a dead channel.
        if ((showStallHelp || uiState.errorMessage != null) && !arrivedBySurfing) {
            delay(60)
            runCatching { retryFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(uiState.isReconnecting) {
        if (uiState.isReconnecting) {
            reconnectWasActive = true
            delay(80)
            runCatching { cancelReconnectFocusRequester.requestFocus() }
        } else if (reconnectWasActive) {
            reconnectWasActive = false
            delay(30)
            runCatching { rootFocusRequester.requestFocus() }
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
                    saveCurrentProgress()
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
            saveCurrentProgress()
            controller.release()
        }
    }

    LaunchedEffect(isPipMode) {
        if (isPipMode) {
            surf.clear()
            hud.showControls = false
            hud.showAudioSyncOverlay = false
            hud.showAudioDialog = false
            hud.showSubtitleDialog = false
            hud.showCastDialog = false
            isScrubbing = false
        } else {
            delay(50)
            runCatching { rootFocusRequester.requestFocus() }
        }
    }

    BackHandler(enabled = !isPipMode && !isLocked) {
        when {
            hud.showAudioDialog || hud.showSubtitleDialog || hud.showCastDialog -> {
                hud.showAudioDialog = false
                hud.showSubtitleDialog = false
                hud.showCastDialog = false
                hud.showControls = false
            }
            dismissTopOverlay() -> Unit
            else -> {
                saveCurrentProgress()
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
                if (code == KeyEvent.KEYCODE_BACK && !hud.showAudioDialog && !hud.showSubtitleDialog && !hud.showCastDialog) {
                    if (native.action == KeyEvent.ACTION_DOWN) {
                        if (native.repeatCount == 0 && uiState.errorMessage == null && dismissTopOverlay()) {
                            consumedBackDown = true
                            return@onPreviewKeyEvent true
                        }
                    } else if (native.action == KeyEvent.ACTION_UP && consumedBackDown) {
                        consumedBackDown = false
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }

                // Live Audio Sync Overlay: Left = negative (-50ms), Right = positive (+50ms), auto-plays video!
                if (hud.showAudioSyncOverlay) {
                    if (native.action == KeyEvent.ACTION_DOWN &&
                        (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)
                    ) {
                        controller.play()
                        val mag = if (native.repeatCount > 6) 100L else 50L
                        controller.adjustAudioDelay(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -mag else +mag)
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }

                if (hud.showAudioDialog || hud.showSubtitleDialog || hud.showCastDialog) {
                    return@onPreviewKeyEvent false
                }

                if (canSurf(session)) {
                    val digit = when (code) {
                        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> code - KeyEvent.KEYCODE_0
                        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> code - KeyEvent.KEYCODE_NUMPAD_0
                        else -> null
                    }
                    val step = when (code) {
                        KeyEvent.KEYCODE_CHANNEL_UP -> 1
                        KeyEvent.KEYCODE_CHANNEL_DOWN -> -1
                        else -> 0
                    }
                    if (digit != null || step != 0) {
                        if (native.action == KeyEvent.ACTION_DOWN) {
                            if (step != 0) surfBy(step, native.repeatCount)
                            else if (digit != null && native.repeatCount == 0) {
                                hud.showControls = false
                                surf.digit(digit)
                            }
                        }
                        return@onPreviewKeyEvent true
                    }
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

                val isOk = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
                    code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A
                val isSideways = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                if (isOk && surf.confirm()) {
                    consumedCenterDown = true
                    return@onPreviewKeyEvent true
                }
                // Let Retry, Next Channel, Back and Cancel receive the remote when they are focused.
                val helpShown = uiState.errorMessage != null || (showStallHelp && uiState.isBuffering)
                if (!isRootFocused && ((helpShown && (isOk || isSideways)) || (uiState.isReconnecting && isOk))) {
                    return@onPreviewKeyEvent false
                }
                val isVertical = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                if (helpShown && isRootFocused && (isOk || isVertical)) {
                    runCatching { retryFocusRequester.requestFocus() }
                    if (isOk) consumedCenterDown = true
                    return@onPreviewKeyEvent true
                }
                if (isSideways && arrowsSurf(session) && !isScrubbing && !hud.isProgressBarFocused &&
                    (!hud.showControls || isRootFocused)) {
                    surfBy(if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1, native.repeatCount)
                    return@onPreviewKeyEvent true
                }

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

                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        val dir = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else +1
                        if ((!hud.showControls && !isUpNextVisible) || hud.isProgressBarFocused || isScrubbing) {
                            if (native.repeatCount == 0) startScrubHold(dir)
                            true
                        } else if (isUpNextVisible && !hud.showControls) {
                            false
                        } else if (isRootFocused) {
                            hud.lastInteractionMs = System.currentTimeMillis()
                            runCatching { playPauseFocusRequester.requestFocus() }
                            true
                        } else {
                            hud.lastInteractionMs = System.currentTimeMillis()
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP -> {
                        if (!hud.showControls) {
                            pingControls(true)
                            true
                        } else if (isRootFocused) {
                            hud.lastInteractionMs = System.currentTimeMillis()
                            val target = if (code == KeyEvent.KEYCODE_DPAD_UP) progressBarFocusRequester else playPauseFocusRequester
                            runCatching { target.requestFocus() }
                            true
                        } else {
                            hud.lastInteractionMs = System.currentTimeMillis()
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
                        } else if (showIntro) {
                            if (native.repeatCount == 0) {
                                consumedCenterDown = true
                                skipOpening()
                            }
                            true
                        } else if (isUpNextVisible && !hud.showControls) {
                            // Let the focused Play Now or Dismiss button receive OK.
                            // If focus is still on the player, default to Play Now.
                            if (isRootFocused) {
                                if (native.repeatCount == 0) {
                                    consumedCenterDown = true
                                    playUpNext()
                                }
                                true
                            } else false
                        } else if (!hud.showControls) {
                            if (native.repeatCount == 0) {
                                consumedCenterDown = true
                                controller.togglePlayPause()
                                pingControls(true)
                            }
                            true
                        } else if (hud.isProgressBarFocused || isRootFocused) {
                            if (native.repeatCount == 0) {
                                consumedCenterDown = true
                                controller.togglePlayPause()
                                hud.lastInteractionMs = System.currentTimeMillis()
                            }
                            true
                        } else {
                            hud.lastInteractionMs = System.currentTimeMillis()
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

        if (isIptvStream && !isLocked && !isPipMode && uiState.activeMediaUri == mediaUri &&
            uiState.activeCastDeviceName == null && uiState.errorMessage == null && !uiState.hasEnded) {
            key(mediaUri) { StreamFrameOverlay(controller) }
        }

        // Touch layer over native VLC surface (tablet/touchscreen):
        // - Tap toggles HUD (or expands PiP), double-tap seeks on tablets or toggles playback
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
                                        } else if (hud.showAudioSyncOverlay) {
                                            hud.showAudioSyncOverlay = false
                                        } else if (isScrubbing) {
                                            confirmScrubAndPlay()
                                        } else if (hud.showControls) {
                                            hud.showControls = false
                                        } else {
                                            pingControls(true)
                                        }
                                    },
                                    onDoubleTap = { tap ->
                                        if (!isPipMode && !hud.showAudioSyncOverlay) {
                                            val third = size.width / 3f
                                            if (!tabletSeek || tap.x in third..(2 * third)) {
                                                controller.togglePlayPause()
                                            } else if (controller.uiState.value.durationMs > 0L) {
                                                if (isScrubbing) cancelScrub()
                                                controller.seekBy(if (tap.x < third) -10_000L else 10_000L)
                                            }
                                            pingControls(true)
                                        }
                                    }
                                )
                            }
                            .then(
                                if (isPipMode) {
                                    pipDragModifier
                                } else {
                                    Modifier.pointerInput(Unit) {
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
                                                    hud.showAudioDialog || hud.showSubtitleDialog || hud.showCastDialog || hud.showAudioSyncOverlay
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
                                                    hud.showControls = false
                                                    onEnterPip()
                                                }
                                            }
                                        )
                                    }
                                }
                            )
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
                    BufferingLabel(liveState)
                    if (uiState.isReconnecting) {
                        Spacer(Modifier.height(12.dp))
                        HudPillButton(
                            icon = Icons.Rounded.Close,
                            label = str(R.string.cancel_reconnect),
                            modifier = Modifier.focusRequester(cancelReconnectFocusRequester),
                            onClick = { controller.cancelReconnect() }
                        )
                    }
                }
            }
        }

        // Give a stalled stream an explicit escape hatch instead of an endless spinner.
        if (showStallHelp && uiState.isBuffering && uiState.errorMessage == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.78f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(str(R.string.still_buffering), style = MaterialTheme.typography.titleLarge, color = Color.White)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HudPillButton(
                            icon = Icons.Rounded.PlayArrow,
                            label = str(R.string.retry_playback),
                            modifier = Modifier.focusRequester(retryFocusRequester),
                            onClick = {
                                showStallHelp = false
                                controller.retryPlayback()
                            }
                        )
                        HudPillButton(icon = Icons.Rounded.Close, label = str(R.string.back_to_browser), onClick = onExit)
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
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HudPillButton(
                            icon = Icons.Rounded.PlayArrow,
                            label = str(R.string.retry_playback),
                            modifier = Modifier.focusRequester(retryFocusRequester),
                            onClick = { controller.retryPlayback() }
                        )
                        if (isIptvStream && session.playlist.size > 1) {
                            HudPillButton(
                                icon = Icons.Rounded.SkipNext,
                                label = str(R.string.next_channel),
                                onClick = { onPlayNext() }
                            )
                        }
                        HudPillButton(icon = Icons.Rounded.Close, label = str(R.string.back_to_browser), onClick = onExit)
                    }
                }
            }
        }

        if (!isPipMode && !isLocked) ChannelBanner(surf, Modifier.align(Alignment.TopEnd))

        // --- Compact Scrub-Only Overlay (when HUD is hidden & user presses Left/Right) ---
        androidx.compose.animation.AnimatedVisibility(
            visible = !isPipMode && !hud.showControls && isScrubbing,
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
            visible = !isPipMode && !isLocked && hud.showControls && uiState.errorMessage == null,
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
                                    saveCurrentProgress()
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
                        isFocused = hud.isProgressBarFocused,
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
                                hud.lastInteractionMs = System.currentTimeMillis()
                            }
                        },
                        modifier = Modifier
                            .focusRequester(progressBarFocusRequester)
                            .onFocusChanged { hud.isProgressBarFocused = it.isFocused }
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
                                        hud.showCastDialog = true
                                    }
                                )
                            }
                            HudPillButton(
                                icon = Icons.Rounded.PictureInPictureAlt,
                                label = "PiP",
                                onClick = {
                                    hud.showControls = false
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
                                        hud.showAudioDialog = true
                                    }
                                )
                                HudPillButton(
                                    icon = Icons.Rounded.Subtitles,
                                    label = str(R.string.subtitles),
                                    onClick = {
                                        pingControls(true)
                                        hud.showSubtitleDialog = true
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
                            HudPillButton(
                                icon = Icons.Rounded.Info,
                                label = str(R.string.playback_info),
                                highlighted = hud.sleepDeadline > 0,
                                onClick = { hud.showTools = true }
                            )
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
                                    if (next == AspectScaleMode.AUTO) {
                                        autoDetectCompletedUri = null
                                        autoDetectRetryToken++
                                        if (isIptvStream) {
                                            scope.launch(Dispatchers.IO) { IptvAspectCache.remove(context, uri) }
                                        }
                                    } else if (isIptvStream) {
                                        autoDetectCompletedUri = uri
                                        scope.launch(Dispatchers.IO) { IptvAspectCache.put(context, uri, next) }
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
            visible = hasTouchscreen && !isPipMode && (hud.showControls || volumeSwipeVisible || isVolumeMuted),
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
                                hud.lastInteractionMs = System.currentTimeMillis()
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
            visible = !isPipMode && hud.showAudioSyncOverlay,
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

        if (showIntro) {
            Box(Modifier.align(Alignment.BottomEnd).padding(28.dp)) {
                com.avp.tv.ui.components.AvpTextPill(
                    icon = Icons.Rounded.SkipNext, label = str(R.string.skip_intro), primary = true,
                    onClick = { skipOpening() }
                )
            }
        }

        // Sleek "Up Next" Corner Card during the final 30 seconds of a non-IPTV playlist video
        // Isolated in its own composable so positionMs ticks NEVER recompose PlayerScreen!
        val nextVideo = if (!session.isIptv && session.currentIndex + 1 < session.playlist.size) {
            session.playlist[session.currentIndex + 1]
        } else null
        if (!isPipMode && !isLocked && !advancing && nextVideo != null && uiState.activeMediaUri == mediaUri &&
            uiState.durationMs > 60_000L && !upNextDismissed && !hud.showControls && !isScrubbing && !hud.showAudioSyncOverlay) {
            UpNextOverlaySlot(
                positionFlow = controller.positionMs,
                durationMs = uiState.durationMs,
                nextTitle = nextVideo.name,
                onPlayNow = { playUpNext() },
                onDismiss = { upNextDismissed = true },
                onVisibilityChanged = { visible -> isUpNextVisible = visible },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 36.dp, bottom = 36.dp)
            )
        }
        }
    }

    if (hud.showTools && !isPipMode && !isLocked) {
        PlaybackTools(controller, uiState, settings, hud.sleepDeadline, uiState.subtitleDelayMs, intro,
            onTimer = { minutes ->
                hud.sleepDeadline = if (minutes == 0) 0L else android.os.SystemClock.elapsedRealtime() + minutes * 60_000L
                hud.showTools = false
            },
            onDelay = {
                controller.setSubtitleDelay(it.coerceIn(-30_000L, 30_000L))
            },
            onDismiss = { hud.showTools = false })
    }

    if (!isPipMode && hud.showAudioDialog) {
        AudioSettingsDialog(
            tracks = uiState.audioTracks,
            selectedId = uiState.selectedAudioTrackId,
            audioDelayMs = uiState.audioDelayMs,
            onSelectTrack = { id ->
                controller.setAudioTrack(id)
                hud.showAudioDialog = false
                hud.showControls = false
            },
            onOpenLiveSync = {
                hud.showAudioDialog = false
                hud.showControls = false
                hud.showAudioSyncOverlay = true
                controller.play()
            },
            onDismiss = { hud.showAudioDialog = false }
        )
    }

    if (!isPipMode && hud.showSubtitleDialog) {
        TrackPickerDialog(
            title = str(R.string.subtitles),
            tracks = uiState.subtitleTracks,
            selectedId = uiState.selectedSubtitleTrackId,
            onSelect = { id ->
                controller.setSubtitleTrack(id)
                hud.showSubtitleDialog = false
                pingControls(true)
            },
            onDismiss = { hud.showSubtitleDialog = false }
        )
    }

    if (!isPipMode && hud.showCastDialog) {
        val castDevices by controller.castDevices.collectAsState()
        val isScanningCast by controller.isScanningCast.collectAsState()
        CastPickerDialog(
            devices = castDevices,
            activeDeviceName = uiState.activeCastDeviceName,
            isScanning = isScanningCast,
            onSelectDevice = { deviceId ->
                controller.selectCastDevice(deviceId)
                hud.showCastDialog = false
                pingControls(true)
            },
            onDismiss = { hud.showCastDialog = false }
        )
    }
}

private class PlaybackHud {
    var showControls by mutableStateOf(true)
    var lastInteractionMs by mutableLongStateOf(System.currentTimeMillis())
    var showAudioDialog by mutableStateOf(false)
    var showAudioSyncOverlay by mutableStateOf(false)
    var showSubtitleDialog by mutableStateOf(false)
    var showTools by mutableStateOf(false)
    var sleepDeadline by mutableStateOf(0L)
    var showCastDialog by mutableStateOf(false)
    var isProgressBarFocused by mutableStateOf(false)
}

// Not inline (unlike Column), so a new percentage recomposes only this label.
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun BufferingLabel(state: State<PlayerUiState>) {
    val current = state.value
    val text = when {
        current.isReconnecting && current.reconnectAttempt > 0 ->
            str(R.string.reconnecting_attempt, current.reconnectAttempt, 3)
        current.isReconnecting -> str(R.string.reconnecting_stream)
        current.bufferingPercent > 0f && current.bufferingPercent < 99f ->
            str(R.string.buffering_pct, current.bufferingPercent.toInt())
        else -> return
    }
    Column {
        Spacer(Modifier.height(10.dp))
        Text(text = text, style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
}
