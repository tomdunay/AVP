package com.avp.tv.player

import com.avp.tv.i18n.str
import com.avp.tv.R
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.avp.tv.data.model.ColorPreset
import com.avp.tv.data.model.DeinterlaceMode
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.HwDecodingMode
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.SharpeningLevel
import com.avp.tv.data.prefs.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import org.videolan.libvlc.Dialog
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.RendererDiscoverer
import org.videolan.libvlc.RendererItem
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

@Immutable
data class TrackOption(
    val id: Int,
    val name: String
)

@Immutable
data class CastDeviceOption(
    val id: String,
    val name: String,
    val type: String
)

enum class AspectScaleMode(@androidx.annotation.StringRes val labelRes: Int, val vlcScale: MediaPlayer.ScaleType) {
    AUTO(R.string.scale_auto, MediaPlayer.ScaleType.SURFACE_BEST_FIT),
    BEST_FIT(R.string.scale_best_fit, MediaPlayer.ScaleType.SURFACE_BEST_FIT),
    FIT_SCREEN(R.string.scale_fit_screen, MediaPlayer.ScaleType.SURFACE_FIT_SCREEN),
    FILL(R.string.scale_fill, MediaPlayer.ScaleType.SURFACE_FILL),
    RATIO_16_9(R.string.scale_ratio_16_9, MediaPlayer.ScaleType.SURFACE_16_9),
    RATIO_4_3(R.string.scale_ratio_4_3, MediaPlayer.ScaleType.SURFACE_4_3),
    ORIGINAL(R.string.scale_original, MediaPlayer.ScaleType.SURFACE_ORIGINAL);

    val label: String get() = str(labelRes)
}

/**
 * Persists detected or manually chosen aspect/scale modes strictly per IPTV channel URL
 * so returning to a channel applies its ideal framing immediately (0ms) without re-running Stage 2.
 */
object IptvAspectCache {
    // v2: v1 stored Auto's detected framing as if the user had picked it (so channels reopened in
    // "Best Fit" instead of Auto). Detected results now live under AUTO_PREFIX keys instead.
    private const val FILE_NAME = "iptv_aspect_modes_v2.json"
    private const val AUTO_PREFIX = "auto|"
    private val lock = Any()
    private var loaded = false
    // LRU-capped at 500 channels so channel surfing never grows the JSON file unboundedly;
    // disk writes are offloaded to a single background thread outside synchronized(lock).
    private const val MAX_ENTRIES = 500
    private val cache = object : LinkedHashMap<String, AspectScaleMode>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AspectScaleMode>?): Boolean =
            size > MAX_ENTRIES
    }
    private val persistExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "avp-aspect-cache").apply { isDaemon = true }
    }

    private fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) return
        runCatching {
            val root = JSONObject(file.readText())
            val keys = root.keys()
            while (keys.hasNext()) {
                val url = keys.next()
                val modeName = root.optString(url, "")
                val mode = AspectScaleMode.entries.firstOrNull { it.name == modeName }
                if (mode != null && mode != AspectScaleMode.AUTO) {
                    cache[url] = mode
                }
            }
        }
    }

    private fun getKey(context: Context, key: String): AspectScaleMode? = synchronized(lock) {
        ensureLoaded(context)
        cache[key]
    }

    private fun putKey(context: Context, key: String, mode: AspectScaleMode) {
        synchronized(lock) {
            ensureLoaded(context)
            if (cache[key] == mode) return
            cache[key] = mode
            persistLocked(context)
        }
    }

    /** Mode the user picked by hand for this channel, if any. */
    fun get(context: Context, streamUrl: String): AspectScaleMode? = getKey(context, streamUrl)

    /** Framing Auto detected for this channel last time (the channel still opens in Auto). */
    fun getDetected(context: Context, streamUrl: String): AspectScaleMode? = getKey(context, AUTO_PREFIX + streamUrl)

    fun putDetected(context: Context, streamUrl: String, mode: AspectScaleMode) {
        if (mode != AspectScaleMode.AUTO) putKey(context, AUTO_PREFIX + streamUrl, mode)
    }

    fun put(context: Context, streamUrl: String, mode: AspectScaleMode) {
        if (mode == AspectScaleMode.AUTO) remove(context, streamUrl) else putKey(context, streamUrl, mode)
    }

    fun remove(context: Context, streamUrl: String) {
        synchronized(lock) {
            ensureLoaded(context)
            if (cache.remove(streamUrl) != null) {
                persistLocked(context)
            }
        }
    }

    private fun persistLocked(context: Context) {
        val snapshot = LinkedHashMap(cache)
        val appCtx = context.applicationContext
        runCatching {
            persistExecutor.execute {
                runCatching {
                    val root = JSONObject()
                    for ((url, mode) in snapshot) {
                        root.put(url, mode.name)
                    }
                    val dir = appCtx.filesDir
                    val target = File(dir, FILE_NAME)
                    val tmp = File(dir, "$FILE_NAME.tmp")
                    tmp.writeText(root.toString())
                    if (!tmp.renameTo(target)) {
                        target.writeText(root.toString())
                        tmp.delete()
                    }
                }
            }
        }
    }
}

enum class AdaptiveQualityTier(val maxHeight: Int, val maxBwKbps: Int, val label: String) {
    AUTO(0, 0, ""),
    CAP_720P(720, 2500, "720p"),
    CAP_480P(480, 1200, "480p"),
    CAP_360P(360, 600, "360p");

    fun nextLowerForHeight(currentHeight: Int): AdaptiveQualityTier? =
        entries.firstOrNull { tier ->
            tier.ordinal > this.ordinal && (currentHeight <= 0 || tier.maxHeight < currentHeight)
        }
}

@Immutable
data class PlayerUiState(
    val activeMediaUri: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val isReconnecting: Boolean = false,
    val reconnectAttempt: Int = 0,
    val bufferingPercent: Float = 0f,
    val durationMs: Long = 0L,
    val playbackRate: Float = 1.0f,
    val scaleMode: AspectScaleMode = AspectScaleMode.AUTO,
    val autoDetectedScaleLabel: String? = null,
    val activeBitrateCapLabel: String? = null,
    val audioTracks: List<TrackOption> = emptyList(),
    val selectedAudioTrackId: Int = -1,
    val audioDelayMs: Long = 0L,
    val subtitleDelayMs: Long = 0L,
    val subtitleTracks: List<TrackOption> = emptyList(),
    val selectedSubtitleTrackId: Int = -1,
    val resolution: String = "",
    val videoFps: Float = 0f,
    val videoAspectRatio: Float = 0f,
    val activeCastDeviceName: String? = null,
    val errorMessage: String? = null,
    val errorUri: String? = null,
    val hasEnded: Boolean = false
)

class VlcPlayerController(
    context: Context,
    initialSettings: AppSettings
) {
    // A private positive ID only. Session zero would expose the system output mix.
    internal val introSessionId = if (initialSettings.skipIntro && initialSettings.learnIntros &&
        !initialSettings.audioPassthrough && context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED) {
        runCatching { context.getSystemService(android.media.AudioManager::class.java)?.generateAudioSessionId() }
            .getOrNull()?.takeIf { it > 0 }
    } else null

    private val recovery = StreamRecovery()
    private var pendingPausedUhdSeek: Long? = null
    private val needsUhdReopen: Boolean
        get() = isFireTv && android.os.Build.VERSION.SDK_INT >= 30 &&
            lastKnownVideoHeight > 1080 && !isEffectivelyLive() &&
            _uiState.value.activeCastDeviceName == null

    private var ignoreStallsUntil = 0L
    private val appContext = context.applicationContext
    private val trackPreferences = TrackPreferences(appContext)
    private var restoredGeneration = -1L
    private val libVlc: LibVLC

    /**
     * The active player. Replaced by a fresh one on every media change (see [playMedia]): LibVLC's
     * set_media() closes the previous input synchronously while holding the player lock, and a slow
     * IPTV server can make that take many seconds. Channel surfing then queued behind it (the video
     * stopped changing) and the UI thread froze on the same lock (ANRs in libvlc_video_set_track).
     * Old players are stopped and released on [reaper] threads, where a stuck stream blocks nothing.
     */
    @Volatile
    private var mediaPlayer: MediaPlayer

    /** True once the active player has been given a media (so changing media means closing an input). */
    private var playerHasInput = false

    /** Bumped when [mediaPlayer] is replaced; PlayerScreen keys its video surface on it. */
    private val _playerGeneration = MutableStateFlow(0)
    val playerGeneration: StateFlow<Int> = _playerGeneration.asStateFlow()

    /** Scale applied to the active player, re-applied to each replacement player. */
    @Volatile
    private var currentVideoScale: MediaPlayer.ScaleType = AspectScaleMode.BEST_FIT.vlcScale

    // Bounded to 4 concurrent teardowns so rapid channel surfing never exhausts hardware MediaCodec slots
    private val reaper = java.util.concurrent.ThreadPoolExecutor(
        4,
        4,
        30L,
        java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue()
    ) { r ->
        Thread(r, "avp-vlc-reaper").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }

    @Volatile
    private var currentSettings: AppSettings = initialSettings

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    // Separate high-frequency (4Hz) position stream so PlayerScreen doesn't recompose 4x/sec during playback or PiP
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    // Chromecast / Renderer discovery state
    private val _castDevices = MutableStateFlow<List<CastDeviceOption>>(emptyList())
    val castDevices: StateFlow<List<CastDeviceOption>> = _castDevices.asStateFlow()
    private val _isScanningCast = MutableStateFlow(false)
    val isScanningCast: StateFlow<Boolean> = _isScanningCast.asStateFlow()

    private val rendererLock = Any()
    private val rendererItems = LinkedHashMap<String, RendererItem>()
    private val activeDiscoverers = mutableListOf<RendererDiscoverer>()
    private var activeRenderer: RendererItem? = null
    private var castMulticastLock: WifiManager.MulticastLock? = null

    @Volatile
    private var pendingSeekMs: Long = 0L
    private var attached = false
    private var attachedLayout: VLCVideoLayout? = null
    private var pendingPlayRequest: Triple<String, List<NetworkFileItem>, Long>? = null
    private var pendingPlayIsRetry = false
    @Volatile
    private var lastUriString: String? = null
    @Volatile
    private var lastSubtitles: List<NetworkFileItem> = emptyList()
    @Volatile
    private var isCurrentStreamLive: Boolean = false

    /**
     * Set by the player screen before [playMedia] when the item is an IPTV channel. Many IPTV HLS
     * streams report a short sliding-window duration (~60 s), so "duration <= 0" alone misses them
     * and a dropped channel would end instead of reconnecting.
     */
    @Volatile var currentIsIptv: Boolean = false

    /** Live for reconnect / resume purposes: a known IPTV channel, or a network stream with no length. */
    private fun isEffectivelyLive(): Boolean =
        isCurrentStreamLive && (currentIsIptv || _uiState.value.durationMs <= 0L)
    private var reconnectAttempts: Int = 0
    private var reconnectRunnable: Runnable? = null
    private var trackRefreshRunnable: Runnable? = null
    // Keep subtitles off by default on every new video until the user explicitly selects a track
    @Volatile private var userSelectedSubtitleForCurrentMedia: Boolean = false
    // Adaptive bitrate step-down guardian for streams suffering constant buffering
    private var currentBitrateTier: AdaptiveQualityTier = AdaptiveQualityTier.AUTO
    @Volatile private var lastKnownVideoHeight: Int = 0
    @Volatile private var heightBeforeStepDown: Int = 0
    @Volatile private var bitrateStepDownExhausted: Boolean = false
    private var hasPlayedSinceOpen: Boolean = false
    private var lastPlayingAtMs: Long = 0L
    private val bufferingStallTimestamps = ArrayDeque<Long>()
    private var sustainedStallRunnable: Runnable? = null
    @Volatile
    private var released = false
    /** Live stream stopped because AVP went to the background; restarted at the live edge on return. */
    private var stoppedForBackground = false
    /** Video views were detached when AVP went to the background (its surface is destroyed then). */
    private var detachedForBackground = false
    private var reattachRunnable: Runnable? = null
    private var backgroundResumeMs = 0L
    private var backgroundWasPlaying = false
    private var pauseAfterBackgroundReload = false
    @Volatile
    private var vlcVolumePercent: Int = 100
    private val mainHandler = Handler(Looper.getMainLooper())
    private val playGeneration = AtomicLong(0L)
    private val vlcExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "avp-vlc-cmd").apply { isDaemon = true }
    }

    private inline fun runVlc(crossinline block: () -> Unit) {
        if (released) return
        runCatching {
            vlcExecutor.execute {
                if (!released) {
                    runCatching { block() }
                }
            }
        }
    }

    /**
     * Runs [block] on [vlcExecutor] with [mp] retained via LibVLC's atomic refcount so a concurrent
     * [retireActivePlayer] on the reaper thread can never free [mp]'s native handle mid-call.
     * Skips [block] if [mp] has already been replaced by a newer player.
     */
    private inline fun runVlcOnPlayer(
        mp: MediaPlayer = mediaPlayer,
        crossinline block: (MediaPlayer) -> Unit
    ) {
        if (released) return
        if (!mp.retain()) return
        val submitted = runCatching {
            vlcExecutor.execute {
                try {
                    if (!released && mp === mediaPlayer) {
                        runCatching { block(mp) }
                    }
                } finally {
                    runCatching { mp.release() }
                }
            }
        }.isSuccess
        if (!submitted) {
            runCatching { mp.release() }
        }
    }

    // Android 7.x (API < 26, e.g. Fire OS 6 AFTMM): SurfaceFlinger rejects LibVLC's mediacodec-dr
    // frame timestamps ("Timestamp ... seems implausible") and displays video early while
    // DolbyAudioStreamOut buffers audio ~160ms; disabling mediacodec-dr keeps full HW decoding
    // while letting LibVLC pace video frames to the audio clock.
    private val isLegacyAndroid7: Boolean =
        android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O

    // Older Fire OS releases need the indirect path. Newer MediaTek decoders can
    // reject UHD configuration without a rendering surface.
    private val isFireTv: Boolean =
        android.os.Build.MANUFACTURER.equals("Amazon", ignoreCase = true)

    private val device = DevicePlaybackProfile(isLegacyAndroid7, isFireTv, android.os.Build.VERSION.SDK_INT)

    init {
        val liveCacheMs = device.liveCache(initialSettings.iptvBufferMs)
        val netCacheMs = device.networkCache(initialSettings.networkCacheMs)
        // Stay at least 12s (~2 standard 6s HLS segments) behind the live edge so segment
        // boundaries never starve PCR or force MediaCodec flushes.
        val liveDelayMs = liveCacheMs.coerceAtLeast(12000)
        val options = arrayListOf(
            "--network-caching=$netCacheMs",
            "--file-caching=500",
            "--live-caching=$liveCacheMs",
            "--adaptive-livedelay=$liveDelayMs",
            "--adaptive-maxbuffer=30000",
            "--adaptive-lowlatency=0",
            "--adaptive-logic=rate",
            "--ipv4-timeout=5000",
            // Plain HTTP / MPEG-TS IPTV: resume the connection inside LibVLC on a dropped socket
            "--http-reconnect",
            "--stats",
            if (isLegacyAndroid7 || isFireTv) "--no-audio-time-stretch" else "--audio-time-stretch"
        )
        val captions = appContext.getSharedPreferences("captions", 0)
        options.add("--freetype-rel-fontsize=" + captions.getInt("size", 16))
        options.add("--freetype-color=" + captions.getInt("color", 16777215))
        options.add("--freetype-background-opacity=" + captions.getInt("background", 0))
        if (isFireTv || introSessionId != null) options.add("--aout=android_audiotrack")
        if (isFireTv) options.add("-v")
        introSessionId?.let { options.add("--audiotrack-session-id=$it") }
        if (initialSettings.audioPassthrough) {
            options.add("--spdif")
        }
        if (initialSettings.hwDecodingMode == HwDecodingMode.DISABLED) {
            options.add("--no-mediacodec")
            options.add("--no-mediacodec-dr")
        } else if (device.disableDirectRendering(initialSettings.hwDecodingMode)) {
            options.add("--no-mediacodec-dr")
        }

        libVlc = LibVLC(context.applicationContext, options)
        Dialog.setCallbacks(libVlc, object : Dialog.Callbacks {
            override fun onDisplay(dialog: Dialog.ErrorMessage) {}
            override fun onDisplay(dialog: Dialog.LoginDialog) {
                dialog.postLogin("Guest", "", false)
            }
            override fun onDisplay(dialog: Dialog.QuestionDialog) {
                dialog.postAction(1)
            }
            override fun onDisplay(dialog: Dialog.ProgressDialog) {}
            override fun onCanceled(dialog: Dialog) {}
            override fun onProgressUpdate(dialog: Dialog.ProgressDialog) {}
        })

        mediaPlayer = createPlayer()
    }

    private fun createPlayer(): MediaPlayer {
        val mp = MediaPlayer(libVlc)
        mp.videoScale = currentVideoScale
        mp.setEventListener { event ->
            // Events still in flight from a replaced player are ignored
            if (released || mp !== mediaPlayer) return@setEventListener
            onPlayerEvent(event)
        }
        return mp
    }

    private fun onPlayerEvent(event: MediaPlayer.Event) {
        when (event.type) {
            MediaPlayer.Event.Vout -> if (event.voutCount == 0) onVideoOutputLost?.invoke()
            MediaPlayer.Event.Opening -> {
                _uiState.update { it.copy(isBuffering = true, errorMessage = null, hasEnded = false) }
            }

            MediaPlayer.Event.Buffering -> {
                val pct = event.buffering
                val newBuffering = pct < 99.5f
                val roundedPct = pct.toInt().coerceIn(0, 100).toFloat()
                val wasBuffering = _uiState.value.isBuffering
                _uiState.update { cur ->
                    if (cur.isBuffering == newBuffering && (!newBuffering || cur.bufferingPercent == roundedPct)) {
                        cur
                    } else {
                        cur.copy(isBuffering = newBuffering, bufferingPercent = roundedPct)
                    }
                }
                if (newBuffering && !wasBuffering) {
                    onBufferingStallStarted()
                } else if (!newBuffering) {
                    cancelSustainedStallTimer()
                }
            }

            MediaPlayer.Event.Playing -> {
                cancelPendingReconnect()
                cancelSustainedStallTimer()
                hasPlayedSinceOpen = true
                lastPlayingAtMs = android.os.SystemClock.elapsedRealtime()
                val gen = playGeneration.get()
                _uiState.update {
                    it.copy(
                        isPlaying = true,
                        isBuffering = false,
                        isReconnecting = false,
                        reconnectAttempt = 0,
                        errorMessage = null,
                        errorUri = null
                    )
                }
                runVlcOnPlayer { mp ->
                    if (playGeneration.get() != gen) return@runVlcOnPlayer
                    if (pendingSeekMs > 0L) {
                        val target = pendingSeekMs
                        pendingSeekMs = 0L
                        mp.setTime(target, true)
                    }
                    val targetRate = _uiState.value.playbackRate
                    if (kotlin.math.abs(mp.rate - targetRate) > 0.01f) {
                        mp.rate = targetRate
                    }
                    if (vlcVolumePercent != 100) {
                        mp.volume = vlcVolumePercent
                    }
                    val len = mp.length.coerceAtLeast(0L)
                    if (len > 0L && playGeneration.get() == gen) {
                        _uiState.update { if (playGeneration.get() == gen) it.copy(durationMs = len) else it }
                    }
                    refreshTracksBlocking(mp, gen)
                }
            }

            MediaPlayer.Event.Paused -> {
                _uiState.update { it.copy(isPlaying = false, isBuffering = false) }
            }

            MediaPlayer.Event.TimeChanged -> {
                // Some broken manifests alternate Playing and EndReached without
                // displaying a frame. Only restore the retry budget after progress.
                if (reconnectAttempts > 0 && event.timeChanged > 0 &&
                    android.os.SystemClock.elapsedRealtime() - lastPlayingAtMs >= 10_000L) {
                    reconnectAttempts = 0
                }
                _positionMs.value = event.timeChanged.coerceAtLeast(0L)
            }

            MediaPlayer.Event.LengthChanged -> {
                _uiState.update { it.copy(durationMs = event.lengthChanged.coerceAtLeast(0L)) }
            }

            MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESDeleted, MediaPlayer.Event.ESSelected -> {
                // Coalesce bursty ES events (5-15 fired back-to-back on stream start) into one JNI query
                scheduleTrackRefresh(playGeneration.get())
            }

            MediaPlayer.Event.EndReached -> {
                if (!(isEffectivelyLive() && tryScheduleLiveReconnect())) {
                    _uiState.update { it.copy(isPlaying = false, isBuffering = false, isReconnecting = false, hasEnded = true) }
                }
            }

            MediaPlayer.Event.EncounteredError -> {
                val uri = lastUriString
                if (uri != null && !isEffectivelyLive() && !stoppedForBackground &&
                    recovery.recoverDecoder(currentSettings.hwDecodingMode != HwDecodingMode.DISABLED)) {
                    playMedia(uri, lastSubtitles, maxOf(pendingSeekMs, currentPositionMs()), isRetry = true)
                } else if (!(isCurrentStreamLive && tryScheduleLiveReconnect())) {
                    _uiState.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            isReconnecting = false,
                            errorMessage = str(R.string.playback_failed),
                            errorUri = lastUriString
                        )
                    }
                }
            }
        }
    }

    fun attachView(videoLayout: VLCVideoLayout) {
        if (released) return
        if (attached) {
            if (attachedLayout === videoLayout) return
            mediaPlayer.detachViews()
        }
        attachedLayout = videoLayout
        mediaPlayer.attachViews(videoLayout, null, true, false)
        attached = true
        pendingPlayRequest?.let { (uri, subs, startMs) ->
            pendingPlayRequest = null
            playMedia(uri, subs, startMs, isRetry = pendingPlayIsRetry)
            schedulePauseAfterBackgroundReload()
        }
    }

    /**
     * Swaps in a fresh [MediaPlayer] and hands the current one to a [reaper] thread to stop and
     * release. Only non-blocking calls touch the old player here (listener, detach), so a stream
     * that takes seconds to close can neither freeze the UI nor hold up the next channel.
     *
     * [newSurface]: also move to a new video surface (PlayerScreen re-keys its VLCVideoLayout on
     * [playerGeneration]). Needed while the old surface is on screen, because the old player's
     * decoder keeps it until its stop() completes.
     */
    private fun retireActivePlayer(newSurface: Boolean) {
        val old = mediaPlayer
        playGeneration.incrementAndGet() // queued commands for the old player are skipped
        runCatching { old.setEventListener(null) }
        if (attached) {
            runCatching { old.detachViews() }
            attached = false
        }
        if (newSurface) attachedLayout = null
        val fresh = createPlayer()
        mediaPlayer = fresh
        playerHasInput = false
        // Read activeRenderer inside vlcExecutor where renderer mutations/releases are serialized,
        // avoiding a UAF if selectCastDevice() or release() runs before this task executes.
        runVlcOnPlayer(fresh) { mp ->
            val renderer = synchronized(rendererLock) { activeRenderer }
            if (renderer != null) {
                runCatching { mp.setRenderer(renderer) }
            }
        }
        if (newSurface) _playerGeneration.update { it + 1 }
        runCatching {
            reaper.execute {
                runCatching { old.stop() }
                runCatching { old.release() }
            }
        }
    }

    /** Re-pause a reload made by [onAppForegrounded] for media the user had paused before leaving. */
    private fun schedulePauseAfterBackgroundReload() {
        if (!pauseAfterBackgroundReload) return
        pauseAfterBackgroundReload = false
        mainHandler.postDelayed({ if (!released) pause() }, 350L)
    }

    /**
     * [videoLayout] is leaving the screen. When the player was replaced, the new surface may already
     * be attached by the time the old one is released, so only detach if this is still the layout in use.
     */
    fun detachView(videoLayout: VLCVideoLayout) {
        if (attachedLayout !== videoLayout) return
        if (!released && attached) {
            mediaPlayer.detachViews()
            attached = false
        }
        attachedLayout = null
    }

    /**
     * Applies updated enhancement settings cleanly.
     * If LibVLC video filters (sharpen / color / deinterlace) changed while playing,
     * seamlessly reloads the active media at the exact current timestamp without ever
     * tearing down LibVLC or VLCVideoLayout.
     */
    fun updateEnhancements(newSettings: AppSettings) {
        if (released) return
        val prev = currentSettings
        currentSettings = newSettings

        // Apply instant audio equalizer for Cinema/Vivid dialogue clarity when debanding/clarity toggled
        applyAudioEnhancement(newSettings.debandingEnabled)

        val videoFilterChanged = prev.sharpeningLevel != newSettings.sharpeningLevel ||
            prev.colorPreset != newSettings.colorPreset ||
            prev.deinterlaceMode != newSettings.deinterlaceMode

        val uri = lastUriString
        if (videoFilterChanged && uri != null && attached) {
            val resumePos = currentPositionMs()
            val wasPaused = !_uiState.value.isPlaying && resumePos > 0L
            playMedia(uri, lastSubtitles, resumePos)
            if (wasPaused) {
                mainHandler.postDelayed({ if (!released) pause() }, 350L)
            }
        }
    }

    private fun applyAudioEnhancement(enabled: Boolean) {
        runVlcOnPlayer { mp ->
            applyAudioEnhancementBlocking(mp, enabled)
        }
    }

    private fun applyAudioEnhancementBlocking(mp: MediaPlayer, enabled: Boolean) {
        runCatching {
            if (enabled) {
                val eq = MediaPlayer.Equalizer.create()
                eq.preAmp = 2.0f
                // Subtle dialogue clarity + cinema warmth across 10 bands
                eq.setAmp(0, 2.0f)  // 60Hz
                eq.setAmp(1, 1.5f)  // 170Hz
                eq.setAmp(4, 2.5f)  // 1kHz (voice)
                eq.setAmp(5, 3.0f)  // 3kHz (clarity)
                eq.setAmp(6, 2.0f)  // 6kHz
                mp.setEqualizer(eq)
            } else {
                mp.setEqualizer(null)
            }
        }
    }

    private fun scheduleTrackRefresh(gen: Long) {
        trackRefreshRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            trackRefreshRunnable = null
            if (released || playGeneration.get() != gen) return@Runnable
            runVlcOnPlayer { mp ->
                if (playGeneration.get() == gen) {
                    refreshTracksBlocking(mp, gen)
                }
            }
        }
        trackRefreshRunnable = r
        mainHandler.postDelayed(r, 70L)
    }

    private fun cancelSustainedStallTimer() {
        sustainedStallRunnable?.let { mainHandler.removeCallbacks(it) }
        sustainedStallRunnable = null
    }

    private fun resetBitrateGuardian() {
        cancelSustainedStallTimer()
        currentBitrateTier = AdaptiveQualityTier.AUTO
        lastKnownVideoHeight = 0
        heightBeforeStepDown = 0
        bitrateStepDownExhausted = false
        hasPlayedSinceOpen = false
        bufferingStallTimestamps.clear()
    }

    private fun canStepDownBitrate(): Boolean {
        if (released || stoppedForBackground) return false
        if (!currentSettings.autoLowerBitrate || !isCurrentStreamLive) return false
        if (bitrateStepDownExhausted || _uiState.value.activeCastDeviceName != null) return false
        return currentBitrateTier.nextLowerForHeight(lastKnownVideoHeight) != null
    }

    private fun onBufferingStallStarted() {
        if (!hasPlayedSinceOpen) return
        val now = android.os.SystemClock.elapsedRealtime()
        // Ignore immediate micro-blips right after Playing fires
        if (now - lastPlayingAtMs < 500L || now < ignoreStallsUntil) return
        recovery.stall()
        if (!canStepDownBitrate()) return
        bufferingStallTimestamps.addLast(now)
        while (bufferingStallTimestamps.isNotEmpty() && now - bufferingStallTimestamps.first() > 18_000L) {
            bufferingStallTimestamps.removeFirst()
        }
        if (bufferingStallTimestamps.size >= 2) {
            tryStepDownBitrate()
            return
        }
        // Also step down immediately if a single stall lasts longer than 4.5s
        cancelSustainedStallTimer()
        val expectedGen = playGeneration.get()
        val r = Runnable {
            sustainedStallRunnable = null
            if (!released && playGeneration.get() == expectedGen && _uiState.value.isBuffering) {
                tryStepDownBitrate()
            }
        }
        sustainedStallRunnable = r
        mainHandler.postDelayed(r, 4_500L)
    }

    private fun tryStepDownBitrate() {
        val uri = lastUriString ?: return
        if (!canStepDownBitrate()) return
        val nextTier = currentBitrateTier.nextLowerForHeight(lastKnownVideoHeight) ?: run {
            bitrateStepDownExhausted = true
            return
        }
        cancelSustainedStallTimer()
        heightBeforeStepDown = lastKnownVideoHeight
        currentBitrateTier = nextTier
        hasPlayedSinceOpen = false
        bufferingStallTimestamps.clear()
        val resumePos = if (isEffectivelyLive()) 0L else currentPositionMs()
        playMedia(uri, lastSubtitles, resumePos, isRetry = true)
    }

    private fun cancelPendingReconnect() {
        reconnectRunnable?.let { mainHandler.removeCallbacks(it) }
        reconnectRunnable = null
    }

    internal fun recoverFrozenChannel() {
        val state = _uiState.value
        if (currentIsIptv && state.isPlaying && !state.isBuffering && !state.isReconnecting &&
            state.activeCastDeviceName == null && !released && !stoppedForBackground) {
            tryScheduleLiveReconnect()
        }
    }

    private fun tryScheduleLiveReconnect(): Boolean {
        val uri = lastUriString ?: return false
        if (released || stoppedForBackground) return false
        if (reconnectRunnable != null) return true
        if (reconnectAttempts >= 3) return false
        recovery.increaseCache()
        reconnectAttempts++
        _uiState.update {
            it.copy(
                isPlaying = false,
                isBuffering = true,
                isReconnecting = true,
                reconnectAttempt = reconnectAttempts,
                errorMessage = null
            )
        }
        val r = Runnable {
            reconnectRunnable = null
            if (!released && !stoppedForBackground) {
                playMedia(uri, lastSubtitles, 0L, isRetry = true)
            }
        }
        reconnectRunnable = r
        mainHandler.postDelayed(r, 1200L * reconnectAttempts)
        return true
    }

    /** Re-opens the current media at the last known position; used by the error/stall overlay. */
    fun retryPlayback() {
        val uri = lastUriString ?: return
        if (released) return
        cancelPendingReconnect()
        cancelSustainedStallTimer()
        reconnectAttempts = 0
        val resumePos = if (isEffectivelyLive()) 0L else currentPositionMs()
        playMedia(uri, lastSubtitles, resumePos, isRetry = true)
    }

    /** Aborts a pending live reconnect and leaves the error overlay with a manual Retry option. */
    fun cancelReconnect() {
        cancelPendingReconnect()
        reconnectAttempts = 0
        _uiState.update {
            it.copy(
                isPlaying = false,
                isBuffering = false,
                isReconnecting = false,
                reconnectAttempt = 0,
                errorMessage = str(R.string.playback_stopped),
                errorUri = lastUriString
            )
        }
    }

    fun playMedia(
        uriString: String,
        sidecarSubtitles: List<NetworkFileItem>,
        startPositionMs: Long,
        isRetry: Boolean = false
    ) {
        if (released) return
        if (isRetry && uriString == lastUriString) onVideoOutputLost?.invoke()
        // Cancel any in-flight reconnect for a previous channel before retiring/queuing so a
        // stale timer can't overwrite pendingPlayRequest before the new surface attaches.
        cancelPendingReconnect()
        cancelSustainedStallTimer()
        if (!isRetry) {
            reconnectAttempts = 0
        }
        if (!isRetry || uriString != lastUriString) {
            resetBitrateGuardian()
            userSelectedSubtitleForCurrentMedia = false
        }
        // Reset UI state immediately (even before an early return on !attached) so Stage 1 auto
        // aspect detection never observes the previous channel's DAR or isPlaying=true.
        _positionMs.value = startPositionMs.coerceAtLeast(0L)
        _uiState.update {
            it.copy(
                activeMediaUri = uriString,
                isPlaying = false,
                isBuffering = true,
                isReconnecting = isRetry,
                bufferingPercent = 0f,
                durationMs = 0L,
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                selectedSubtitleTrackId = -1,
                resolution = "",
                videoFps = 0f,
                videoAspectRatio = 0f,
                audioDelayMs = 0L,
                subtitleDelayMs = 0L,
                activeBitrateCapLabel = currentBitrateTier.label.ifEmpty { null },
                errorMessage = null,
                errorUri = null,
                hasEnded = false
            )
        }
        if (attached && playerHasInput) {
            // Never set_media() on a player that already has a stream: start this one on a fresh
            // player + surface, and let the old one close its stream on a reaper thread.
            retireActivePlayer(newSurface = true)
        }
        if (!attached) {
            pendingPlayRequest = Triple(uriString, sidecarSubtitles, startPositionMs)
            pendingPlayIsRetry = isRetry
            return
        }
        recovery.open(isRetry)
        playerHasInput = true
        lastUriString = uriString
        com.avp.tv.CrashLog.notePlaying(uriString)
        lastSubtitles = sidecarSubtitles
        isCurrentStreamLive = FileFormatUtils.isStreamUri(uriString)
        pendingPausedUhdSeek = null
        // Fire OS 8 can stall after flushing a paused UHD surface. Seek during
        // demux startup instead of flushing the new decoder a second time.
        val openAt = if (needsUhdReopen && isRetry) startPositionMs.coerceAtLeast(0L) else 0L
        pendingSeekMs = if (openAt > 0L) 0L else startPositionMs.coerceAtLeast(0L)
        val gen = playGeneration.incrementAndGet()
        val live = isCurrentStreamLive
        val s = if (recovery.software) currentSettings.copy(hwDecodingMode = HwDecodingMode.DISABLED) else currentSettings
        val cacheMs = recovery.cache(if (live) device.liveCache(s.iptvBufferMs) else device.networkCache(s.networkCacheMs))

        // Run blocking LibVLC teardown + open + play off the Main Thread so switching channels/videos
        // while another stream is buffering NEVER hangs the UI!
        val targetPlayer = mediaPlayer
        runVlcOnPlayer(targetPlayer) { mp ->
            if (playGeneration.get() != gen) return@runVlcOnPlayer

            runCatching { mp.setAudioDelay(0L) }
            val media = Media(libVlc, Uri.parse(uriString))
            if (openAt > 0L) media.addOption(":start-time=" + openAt / 1000.0)

            val filters = mutableListOf<String>()
            if (s.sharpeningLevel != SharpeningLevel.OFF) {
                filters.add("sharpen")
                val sigma = when (s.sharpeningLevel) {
                    SharpeningLevel.SUBTLE -> 0.08f
                    SharpeningLevel.MEDIUM -> 0.16f
                    SharpeningLevel.STRONG -> 0.28f
                    SharpeningLevel.OFF -> 0f
                }
                media.addOption(":sharpen-sigma=$sigma")
            }

            if (s.colorPreset != ColorPreset.STANDARD) {
                filters.add("adjust")
                media.addOption(":contrast=${s.colorPreset.contrast}")
                media.addOption(":saturation=${s.colorPreset.saturation}")
                media.addOption(":brightness=${1.0f + s.colorPreset.brightness}")
                media.addOption(":gamma=${s.colorPreset.gamma}")
            }

            val disableDr = device.disableDirectRendering(s.hwDecodingMode, filters.isNotEmpty())
            if (filters.isNotEmpty()) media.addOption(":video-filter=${filters.joinToString(":")}")
            if (disableDr) media.addOption(":no-mediacodec-dr")
            media.setHWDecoderEnabled(
                s.hwDecodingMode != HwDecodingMode.DISABLED,
                !disableDr && s.hwDecodingMode == HwDecodingMode.FULL
            )

            if (s.deinterlaceMode != DeinterlaceMode.AUTO) {
                media.addOption(":deinterlace=${s.deinterlaceMode.vlcValue}")
                if (s.deinterlaceMode == DeinterlaceMode.ON) {
                    media.addOption(":deinterlace-mode=blend")
                }
            }

            if (live) {
                val liveCacheMs = cacheMs
                val liveDelayMs = liveCacheMs.coerceAtLeast(12000)
                val tier = currentBitrateTier
                media.addOption(":network-caching=$liveCacheMs")
                media.addOption(":live-caching=$liveCacheMs")
                media.addOption(":adaptive-livedelay=$liveDelayMs")
                media.addOption(":adaptive-maxbuffer=30000")
                media.addOption(":adaptive-lowlatency=0")
                media.addOption(if (tier == AdaptiveQualityTier.CAP_360P) ":adaptive-logic=lowest" else ":adaptive-logic=rate")
                if (tier != AdaptiveQualityTier.AUTO) {
                    media.addOption(":adaptive-maxheight=${tier.maxHeight}")
                    media.addOption(":adaptive-bw=${tier.maxBwKbps}")
                }
            } else {
                val netCacheMs = cacheMs
                media.addOption(":network-caching=$netCacheMs")
            }

            // Never auto-enable subtitles when opening a video; sidecar tracks remain selectable in the Subtitles menu
            media.addOption(":no-sub-autodetect-file")
            sidecarSubtitles.forEach { sub ->
                media.addSlave(
                    IMedia.Slave(
                        IMedia.Slave.Type.Subtitle,
                        0,
                        sub.fullUri
                    )
                )
            }

            if (playGeneration.get() != gen || mp !== mediaPlayer) {
                media.release()
                return@runVlcOnPlayer
            }

            applyAudioEnhancementBlocking(mp, s.debandingEnabled)
            mp.media = media
            media.release()
            if (playGeneration.get() == gen && mp === mediaPlayer) {
                mp.play()
            }
        }
    }

    fun togglePlayPause() {
        if (pendingPausedUhdSeek != null) return play()
        runVlcOnPlayer { mp ->
            if (mp.isPlaying) {
                mp.pause()
            } else {
                mp.play()
            }
        }
    }

    fun play() {
        val target = pendingPausedUhdSeek
        val uri = lastUriString
        if (target != null && uri != null && needsUhdReopen) {
            pendingPausedUhdSeek = null
            playMedia(uri, lastSubtitles, target, isRetry = true)
            return
        }
        runVlcOnPlayer { mp ->
            if (!mp.isPlaying) {
                mp.play()
            }
        }
    }

    fun pause() {
        runVlcOnPlayer { mp ->
            if (mp.isPlaying) {
                mp.pause()
            }
        }
    }

    /**
     * AVP left the screen (Home pressed, another app opened). Without this LibVLC keeps decoding
     * in the background, and on a Fire TV the throttled background process produces choppy audio.
     * Playback is stopped and [onAppForegrounded] reloads it on the new video surface: live streams
     * at the live edge, everything else at the saved position. Reloading (instead of un-pausing)
     * is what guarantees a picture: LibVLC's old video output died with the old surface.
     * Casting is left alone: it plays on the TV.
     */
    fun onAppBackgrounded() {
        if (released || _uiState.value.activeCastDeviceName != null) return
        reattachRunnable?.let { mainHandler.removeCallbacks(it) }
        reattachRunnable = null
        if (lastUriString != null && !stoppedForBackground) {
            val state = _uiState.value
            val isLive = isEffectivelyLive()
            backgroundResumeMs = if (isLive) 0L else currentPositionMs()
            // Already ended or failed: nothing to restart
            backgroundWasPlaying = state.isPlaying || state.isBuffering || state.isReconnecting
            stoppedForBackground = !state.hasEnded && state.errorMessage == null
            cancelPendingReconnect()
            cancelSustainedStallTimer()
            _uiState.update { it.copy(isPlaying = false, isBuffering = false, isReconnecting = false) }
            if (attached) detachedForBackground = true
            // Retire the player rather than stop() it: stopping closes the stream under the player
            // lock, and reattaching on return would wait on that lock (ANR) if the stream is slow.
            // The surface is destroyed while away anyway, so the layout itself can be kept.
            retireActivePlayer(newSurface = false)
        }
        // Android destroys the SurfaceView's surface while AVP is off screen. If LibVLC stays
        // attached to it, its video output is left on a dead surface and comes back as a black
        // screen (with or without audio). Detach now; reattach to the new surface on return.
        if (attached) {
            runCatching { mediaPlayer.detachViews() }
            attached = false
            detachedForBackground = true
        }
    }

    /**
     * AVP is back on screen: reattach the video views once the new surface exists, then reload
     * what [onAppBackgrounded] stopped so it plays again. If the user had paused it before leaving,
     * it is reloaded at the same spot and paused again, so the frame shows instead of black.
     */
    fun onAppForegrounded() {
        if (released) return
        if (stoppedForBackground) {
            stoppedForBackground = false
            val uri = lastUriString
            if (uri != null) {
                val startMs = backgroundResumeMs
                pauseAfterBackgroundReload = !backgroundWasPlaying && startMs > 0L
                if (attached) {
                    playMedia(uri, lastSubtitles, startMs)
                    schedulePauseAfterBackgroundReload()
                } else {
                    // Queued: attachView() starts it once the new surface is ready
                    pendingPlayRequest = Triple(uri, lastSubtitles, startMs)
                    pendingPlayIsRetry = false
                }
            }
        }
        if (detachedForBackground) {
            detachedForBackground = false
            reattachWhenSurfaceReady(attempt = 0)
        }
    }

    private fun reattachWhenSurfaceReady(attempt: Int) {
        reattachRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            reattachRunnable = null
            if (released || attached) return@Runnable
            val layout = attachedLayout ?: return@Runnable
            val surfaceView = findVideoSurfaceView(layout, requireSized = false)
            // No SurfaceView yet means LibVLC creates one on attach: nothing to wait for
            val ready = surfaceView == null || (surfaceView.holder.surface.isValid &&
                surfaceView.width > 0 && surfaceView.height > 0)
            // Stop waiting after ~3s and attach anyway so playback is never stuck
            if (ready || attempt >= 60) {
                attachView(layout)
            } else {
                reattachWhenSurfaceReady(attempt + 1)
            }
        }
        reattachRunnable = r
        mainHandler.postDelayed(r, if (attempt == 0) 0L else 50L)
    }

    internal var onVideoOutputLost: (() -> Unit)? = null

    internal fun videoSurface(): SurfaceView? = attachedLayout?.let { findVideoSurfaceView(it) }

    private fun findVideoSurfaceView(view: View, requireSized: Boolean = true): SurfaceView? {
        val byId = view.findViewById<View>(org.videolan.R.id.surface_video) as? SurfaceView
        if (byId != null && (!requireSized || (byId.width > 0 && byId.height > 0))) return byId
        if (view is SurfaceView && (!requireSized || (view.width > 0 && view.height > 0))) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findVideoSurfaceView(view.getChildAt(i), requireSized)?.let { return it }
            }
        }
        return null
    }

    private fun captureSurfaceBitmap(width: Int, height: Int, onCaptured: (Bitmap?) -> Unit) {
        val layout = if (released) null else attachedLayout
        val surfaceView = layout?.let { findVideoSurfaceView(it, requireSized = true) }
        if (surfaceView == null || !surfaceView.holder.surface.isValid || surfaceView.width <= 0 || surfaceView.height <= 0) {
            onCaptured(null)
            return
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        runCatching {
            PixelCopy.request(
                surfaceView,
                bitmap,
                { result ->
                    if (result == PixelCopy.SUCCESS) {
                        onCaptured(bitmap)
                    } else {
                        bitmap.recycle()
                        onCaptured(null)
                    }
                },
                mainHandler
            )
        }.onFailure {
            bitmap.recycle()
            onCaptured(null)
        }
    }

    fun capturePreviewFrame(onCaptured: (ImageBitmap?) -> Unit) {
        captureSurfaceBitmap(320, 180) { bmp -> onCaptured(bmp?.asImageBitmap()) }
    }

    /** Captures a lightweight 160x90 frame for Stage 2 burned-in black bar analysis. */
    fun captureAnalysisBitmap(onCaptured: (Bitmap?) -> Unit) {
        captureSurfaceBitmap(160, 90, onCaptured)
    }

    /** Captures a frame large enough for a Home tile. */
    fun captureTilePicture(onCaptured: (Bitmap?) -> Unit) = captureSurfaceBitmap(480, 270, onCaptured)

    fun seekBy(deltaMs: Long) = seekTo(_positionMs.value + deltaMs)

    fun seekTo(positionMs: Long) {
        if (released) return
        val duration = _uiState.value.durationMs.coerceAtLeast(0L)
        val target = positionMs.coerceIn(0L, if (duration > 0L) duration else Long.MAX_VALUE)
        ignoreStallsUntil = android.os.SystemClock.elapsedRealtime() + 2500L
        pendingPausedUhdSeek = target.takeIf { needsUhdReopen && !_uiState.value.isPlaying }
        _positionMs.value = target
        runVlcOnPlayer { mp ->
            val nativeDur = mp.length.coerceAtLeast(duration)
            val clamped = target.coerceIn(0L, if (nativeDur > 0L) nativeDur else Long.MAX_VALUE)
            mp.setTime(clamped, true)
        }
    }

    fun setAudioTrack(trackId: Int) {
        if (released) return
        _uiState.update { it.copy(selectedAudioTrackId = trackId) }
        val uri = _uiState.value.activeMediaUri ?: return
        runVlcOnPlayer { mp ->
            mp.audioTrack = trackId
            trackPreferences.update(uri) { it.copy(audio = trackId) }
        }
    }

    fun adjustAudioDelay(deltaMs: Long) {
        if (released) return
        val nextMs = (_uiState.value.audioDelayMs + deltaMs).coerceIn(-10_000L, 10_000L)
        _uiState.update { it.copy(audioDelayMs = nextMs) }
        val uri = _uiState.value.activeMediaUri ?: return
        runVlcOnPlayer { mp ->
            mp.setAudioDelay(nextMs * 1000L)
            trackPreferences.update(uri) { it.copy(audioMs = nextMs) }
        }
    }

    fun setSubtitleDelay(milliseconds: Long) {
        val uri = _uiState.value.activeMediaUri ?: return
        _uiState.update { it.copy(subtitleDelayMs = milliseconds) }
        runVlcOnPlayer { mp ->
            mp.setSpuDelay(milliseconds * 1000L)
            trackPreferences.update(uri) { it.copy(subtitleMs = milliseconds) }
        }
    }

    fun setSubtitleTrack(trackId: Int) {
        if (released) return
        userSelectedSubtitleForCurrentMedia = true
        _uiState.update { it.copy(selectedSubtitleTrackId = trackId) }
        val uri = _uiState.value.activeMediaUri ?: return
        runVlcOnPlayer { mp ->
            mp.spuTrack = trackId
            trackPreferences.update(uri) { it.copy(subtitle = trackId) }
        }
    }

    fun cyclePlaybackRate() {
        if (released) return
        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val cur = _uiState.value.playbackRate
        val idx = speeds.indexOfFirst { kotlin.math.abs(it - cur) < 0.05f }
        val next = speeds[(idx + 1) % speeds.size]
        _uiState.update { it.copy(playbackRate = next) }
        runVlcOnPlayer { mp -> mp.rate = next }
    }

    fun cycleScaleMode(): AspectScaleMode {
        if (released) return _uiState.value.scaleMode
        val modes = AspectScaleMode.entries
        val next = modes[(_uiState.value.scaleMode.ordinal + 1) % modes.size]
        setScaleMode(next)
        return next
    }

    fun setScaleMode(mode: AspectScaleMode) {
        if (released) return
        _uiState.update { it.copy(scaleMode = mode, autoDetectedScaleLabel = null) }
        currentVideoScale = mode.vlcScale
        runVlcOnPlayer { mp -> mp.videoScale = mode.vlcScale }
    }

    /** Applies a Stage 1 / Stage 2 auto-detected scale while keeping the HUD in Auto mode. */
    fun applyAutoDetectedScale(effectiveMode: AspectScaleMode, label: String?) {
        if (released) return
        var applied = false
        _uiState.update {
            if (it.scaleMode == AspectScaleMode.AUTO) {
                applied = true
                it.copy(autoDetectedScaleLabel = label)
            } else {
                it
            }
        }
        if (!applied) return
        // Update synchronously so a subsequent retireActivePlayer() inherits the detected scale!
        currentVideoScale = effectiveMode.vlcScale
        runVlcOnPlayer { mp ->
            if (_uiState.value.scaleMode == AspectScaleMode.AUTO) {
                mp.videoScale = effectiveMode.vlcScale
            }
        }
    }

    private fun refreshTracksBlocking(mp: MediaPlayer, expectedGen: Long) {
        if (released || playGeneration.get() != expectedGen) return
        val audio = mp.audioTracks?.map { TrackOption(it.id, it.name ?: str(R.string.track_n, it.id)) } ?: emptyList()
        val subs = mp.spuTracks?.map { TrackOption(it.id, it.name ?: str(R.string.subtitle_n, it.id)) } ?: emptyList()
        var fps = 0f
        var resolution = ""
        var dar = 0f
        runCatching {
            val vt = mp.currentVideoTrack
            if (vt != null) {
                if (vt.frameRateDen > 0 && vt.frameRateNum > 0) {
                    fps = vt.frameRateNum.toFloat() / vt.frameRateDen.toFloat()
                }
                if (vt.width > 0 && vt.height > 0) {
                    resolution = vt.width.toString() + " x " + vt.height
                    lastKnownVideoHeight = vt.height
                    // If stepping down did not lower the stream height, no lower variant exists —
                    // mark exhausted so we never loop reloads on a single-bitrate stream.
                    if (heightBeforeStepDown > 0) {
                        if (vt.height >= heightBeforeStepDown) bitrateStepDownExhausted = true
                        heightBeforeStepDown = 0
                    }
                    val sar = if (vt.sarNum > 0 && vt.sarDen > 0) {
                        vt.sarNum.toFloat() / vt.sarDen.toFloat()
                    } else 1f
                    val computed = (vt.width.toFloat() * sar) / vt.height.toFloat()
                    if (computed in 0.2f..5.0f) {
                        dar = computed
                    }
                }
            }
        }
        if (restoredGeneration != expectedGen && _uiState.value.isPlaying) {
            val uri = _uiState.value.activeMediaUri ?: return
            val choices = trackPreferences.read(uri)
            if (released || playGeneration.get() != expectedGen) return
            restoredGeneration = expectedGen
            choices.audio?.takeIf { id -> audio.any { it.id == id } }?.let { mp.audioTrack = it }
            choices.subtitle?.takeIf { id -> subs.any { it.id == id } }?.let {
                userSelectedSubtitleForCurrentMedia = true
                mp.spuTrack = it
            }
            if (choices.audioMs != 0L) mp.setAudioDelay(choices.audioMs * 1000)
            if (choices.subtitleMs != 0L) mp.setSpuDelay(choices.subtitleMs * 1000)
            _uiState.update { state ->
                if (playGeneration.get() == expectedGen) state.copy(audioDelayMs = choices.audioMs,
                    subtitleDelayMs = choices.subtitleMs) else state
            }
        }
        val audioTrack = mp.audioTrack
        var spuTrack = mp.spuTrack
        if (!userSelectedSubtitleForCurrentMedia && spuTrack != -1) {
            runCatching { mp.spuTrack = -1 }
            spuTrack = -1
        }
        if (released || playGeneration.get() != expectedGen) return
        _uiState.update { cur ->
            if (playGeneration.get() != expectedGen) return@update cur
            val nextFps = if (fps > 0f) fps else cur.videoFps
            val nextDar = if (dar > 0f) dar else cur.videoAspectRatio
            if (cur.audioTracks == audio &&
                cur.selectedAudioTrackId == audioTrack &&
                cur.subtitleTracks == subs &&
                cur.selectedSubtitleTrackId == spuTrack &&
                (resolution.isEmpty() || cur.resolution == resolution) &&
                cur.videoFps == nextFps &&
                cur.videoAspectRatio == nextDar
            ) {
                cur
            } else {
                cur.copy(
                    audioTracks = audio,
                    selectedAudioTrackId = audioTrack,
                    subtitleTracks = subs,
                    selectedSubtitleTrackId = spuTrack,
                    resolution = resolution.ifEmpty { cur.resolution },
                    videoFps = nextFps,
                    videoAspectRatio = nextDar
                )
            }
        }
    }

    fun setVlcVolumePercent(percent: Int) {
        if (released) return
        val clamped = percent.coerceIn(0, 100)
        vlcVolumePercent = clamped
        runVlcOnPlayer { mp -> mp.volume = clamped }
    }

    fun currentVlcVolumePercent(): Int = vlcVolumePercent

    fun samplePlayback(callback: (PlaybackMetrics) -> Unit) {
        val generation = playGeneration.get()
        runVlcOnPlayer { mp ->
            val media = mp.media ?: return@runVlcOnPlayer
            val stats = try { media.stats } finally { media.release() }
            val chapters = mp.getChapters(mp.title.coerceAtLeast(0)).orEmpty().map {
                it.timeOffset to it.name.orEmpty()
            }
            val sample = PlaybackMetrics((stats?.inputBitrate ?: 0f) * 8f,
                stats?.displayedPictures ?: 0, stats?.lostPictures ?: 0, chapters)
            mainHandler.post {
                if (!released && generation == playGeneration.get()) callback(sample)
            }
        }
    }

    fun currentPositionMs(): Long = if (released) 0L else _positionMs.value.coerceAtLeast(0L)
    fun currentDurationMs(): Long = if (released) 0L else _uiState.value.durationMs.coerceAtLeast(0L)

    // --- Chromecast / Renderer Discovery & Casting ---

    fun startCastDiscovery() {
        if (released) return
        _isScanningCast.value = true
        runVlc {
            stopCastDiscoveryBlocking(clearDevices = false)
            runCatching {
                val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                castMulticastLock = wifi?.createMulticastLock("avp_cast_discovery")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
            val descriptions = runCatching { RendererDiscoverer.list(libVlc) }.getOrNull() ?: emptyArray()
            for (desc in descriptions) {
                runCatching {
                    val discoverer = RendererDiscoverer(libVlc, desc.name)
                    discoverer.setEventListener { event ->
                        if (released) return@setEventListener
                        val item = event.item ?: return@setEventListener
                        val key = item.name.ifBlank { item.displayName }
                        when (event.type) {
                            RendererDiscoverer.Event.ItemAdded -> {
                                synchronized(rendererLock) {
                                    if (!rendererItems.containsKey(key)) {
                                        item.retain()
                                        rendererItems[key] = item
                                    }
                                    publishCastDevicesLocked()
                                }
                            }
                            RendererDiscoverer.Event.ItemDeleted -> {
                                synchronized(rendererLock) {
                                    // rendererItems and activeRenderer hold independent retains
                                    rendererItems.remove(key)?.let { removed ->
                                        runCatching { removed.release() }
                                    }
                                    publishCastDevicesLocked()
                                }
                            }
                        }
                    }
                    if (discoverer.start()) {
                        synchronized(rendererLock) { activeDiscoverers.add(discoverer) }
                    } else {
                        runCatching { discoverer.release() }
                    }
                }
            }
        }
    }

    fun stopCastDiscovery() {
        _isScanningCast.value = false
        runVlc { stopCastDiscoveryBlocking(clearDevices = false) }
    }

    private fun stopCastDiscoveryBlocking(clearDevices: Boolean) {
        val toStop = synchronized(rendererLock) {
            val list = activeDiscoverers.toList()
            activeDiscoverers.clear()
            list
        }
        for (d in toStop) {
            runCatching { d.setEventListener(null) }
            runCatching { d.stop() }
            runCatching { d.release() }
        }
        runCatching {
            castMulticastLock?.let { if (it.isHeld) it.release() }
            castMulticastLock = null
        }
        if (clearDevices) {
            synchronized(rendererLock) {
                // rendererItems and activeRenderer hold independent retains
                rendererItems.values.forEach { item ->
                    runCatching { item.release() }
                }
                rendererItems.clear()
                _castDevices.value = emptyList()
            }
        }
    }

    private fun publishCastDevicesLocked() {
        _castDevices.value = rendererItems.entries.map { (id, item) ->
            CastDeviceOption(
                id = id,
                name = item.displayName.ifBlank { id },
                type = item.type.ifBlank { "chromecast" }
            )
        }.sortedBy { it.name.lowercase() }
    }

    fun selectCastDevice(deviceId: String?) {
        if (released) return
        val resumePos = currentPositionMs()
        val uri = lastUriString
        val subs = lastSubtitles
        val targetItem = if (deviceId == null) {
            null
        } else {
            synchronized(rendererLock) {
                rendererItems[deviceId]?.also { it.retain() }
            } ?: return
        }

        val displayName = targetItem?.let { it.displayName.ifBlank { deviceId } }
        _uiState.update { it.copy(activeCastDeviceName = displayName, isBuffering = targetItem != null) }

        val submitted = runCatching {
            vlcExecutor.execute {
                if (released) {
                    runCatching { targetItem?.release() }
                    return@execute
                }
                val prev = synchronized(rendererLock) {
                    val p = activeRenderer
                    activeRenderer = targetItem
                    p
                }
                val mp = mediaPlayer
                if (mp.retain()) {
                    try {
                        runCatching { mp.setRenderer(targetItem) }
                    } finally {
                        runCatching { mp.release() }
                    }
                }
                if (prev != null) {
                    runCatching { prev.release() }
                }
                if (uri != null) {
                    mainHandler.post {
                        if (!released && (targetItem != null || attached)) playMedia(uri, subs, resumePos)
                    }
                }
            }
        }.isSuccess
        if (!submitted) {
            runCatching { targetItem?.release() }
            _uiState.update { it.copy(activeCastDeviceName = null, isBuffering = false) }
        }
    }

    fun release() {
        if (released) return
        released = true
        com.avp.tv.CrashLog.notePlaying(null)
        playGeneration.incrementAndGet()
        cancelPendingReconnect()
        cancelSustainedStallTimer()
        trackRefreshRunnable?.let { mainHandler.removeCallbacks(it) }
        trackRefreshRunnable = null
        reattachRunnable?.let { mainHandler.removeCallbacks(it) }
        reattachRunnable = null
        _isScanningCast.value = false
        // Clear listener and detach views immediately on main thread (<1ms, no native input lock)
        runCatching { mediaPlayer.setEventListener(null) }
        if (attached) {
            runCatching { mediaPlayer.detachViews() }
            attached = false
        }
        attachedLayout = null

        // Run blocking LibVLC stop() & native release() on the serialized VLC executor so
        // closing PiP or pressing Back from a stalled/buffering stream NEVER freezes the UI!
        val mp = mediaPlayer
        val vlc = libVlc
        runCatching {
            vlcExecutor.execute {
                stopCastDiscoveryBlocking(clearDevices = true)
                val active = synchronized(rendererLock) {
                    val a = activeRenderer
                    activeRenderer = null
                    a
                }
                runCatching { mp.setRenderer(null) }
                runCatching { active?.release() }
                runCatching { mp.stop() }
                runCatching { mp.release() }
                runCatching { Dialog.setCallbacks(vlc, null) }
                runCatching { vlc.release() }
            }
            vlcExecutor.shutdown()
        }
        // Retired players still closing their streams finish on their own; then the pool empties
        runCatching { reaper.shutdown() }
    }
}
