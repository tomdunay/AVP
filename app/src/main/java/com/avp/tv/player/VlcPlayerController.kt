package com.avp.tv.player

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.avp.tv.data.model.ColorPreset
import com.avp.tv.data.model.DeinterlaceMode
import com.avp.tv.data.model.HwDecodingMode
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.SharpeningLevel
import com.avp.tv.data.prefs.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.videolan.libvlc.Dialog
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout

data class TrackOption(
    val id: Int,
    val name: String
)

enum class AspectScaleMode(val label: String, val vlcScale: MediaPlayer.ScaleType) {
    BEST_FIT("Best Fit", MediaPlayer.ScaleType.SURFACE_BEST_FIT),
    FIT_SCREEN("Fit Screen", MediaPlayer.ScaleType.SURFACE_FIT_SCREEN),
    FILL("Fill", MediaPlayer.ScaleType.SURFACE_FILL),
    RATIO_16_9("16:9", MediaPlayer.ScaleType.SURFACE_16_9),
    RATIO_4_3("4:3", MediaPlayer.ScaleType.SURFACE_4_3),
    ORIGINAL("Original", MediaPlayer.ScaleType.SURFACE_ORIGINAL)
}

data class PlayerUiState(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val isReconnecting: Boolean = false,
    val bufferingPercent: Float = 0f,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackRate: Float = 1.0f,
    val scaleMode: AspectScaleMode = AspectScaleMode.BEST_FIT,
    val audioTracks: List<TrackOption> = emptyList(),
    val selectedAudioTrackId: Int = -1,
    val audioDelayMs: Long = 0L,
    val subtitleTracks: List<TrackOption> = emptyList(),
    val selectedSubtitleTrackId: Int = -1,
    val videoFps: Float = 0f,
    val errorMessage: String? = null,
    val hasEnded: Boolean = false
)

class VlcPlayerController(
    context: Context,
    initialSettings: AppSettings
) {
    private val libVlc: LibVLC
    private val mediaPlayer: MediaPlayer

    @Volatile
    private var currentSettings: AppSettings = initialSettings

    private val _uiState = MutableStateFlow(PlayerUiState(playbackRate = initialSettings.defaultPlaybackSpeed))
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var pendingSeekMs: Long = 0L
    private var attached = false
    private var attachedLayout: VLCVideoLayout? = null
    private var pendingPlayRequest: Triple<String, List<NetworkFileItem>, Long>? = null
    private var lastUriString: String? = null
    private var lastSubtitles: List<NetworkFileItem> = emptyList()
    private var isCurrentStreamLive: Boolean = false
    private var reconnectAttempts: Int = 0
    private var reconnectRunnable: Runnable? = null
    @Volatile
    private var released = false
    private val mainHandler = Handler(Looper.getMainLooper())

    init {
        val liveDelayMs = initialSettings.iptvBufferMs.coerceAtLeast(5000)
        val options = arrayListOf(
            "--network-caching=${initialSettings.networkCacheMs}",
            "--file-caching=500",
            "--live-caching=${initialSettings.iptvBufferMs}",
            "--adaptive-livedelay=$liveDelayMs",
            "--adaptive-maxbuffer=30000",
            "--adaptive-lowlatency=0",
            "--no-stats",
            "--audio-time-stretch"
        )
        if (initialSettings.audioPassthrough) {
            options.add("--spdif")
        }
        if (initialSettings.hwDecodingMode == HwDecodingMode.DISABLED) {
            options.add("--no-mediacodec")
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

        mediaPlayer = MediaPlayer(libVlc)
        mediaPlayer.videoScale = AspectScaleMode.BEST_FIT.vlcScale

        mediaPlayer.setEventListener { event ->
            if (released) return@setEventListener
            when (event.type) {
                MediaPlayer.Event.Opening -> {
                    _uiState.update { it.copy(isBuffering = true, errorMessage = null, hasEnded = false) }
                }

                MediaPlayer.Event.Buffering -> {
                    val pct = event.buffering
                    _uiState.update {
                        it.copy(
                            isBuffering = pct < 99.5f,
                            bufferingPercent = pct
                        )
                    }
                }

                MediaPlayer.Event.Playing -> {
                    reconnectAttempts = 0
                    cancelPendingReconnect()
                    if (pendingSeekMs > 0L) {
                        val target = pendingSeekMs
                        pendingSeekMs = 0L
                        mediaPlayer.setTime(target, true)
                    }
                    if (currentSettings.defaultPlaybackSpeed != 1.0f) {
                        mediaPlayer.rate = currentSettings.defaultPlaybackSpeed
                    }
                    refreshTracks()
                    _uiState.update {
                        it.copy(
                            isPlaying = true,
                            isBuffering = false,
                            isReconnecting = false,
                            durationMs = mediaPlayer.length.coerceAtLeast(0L),
                            errorMessage = null
                        )
                    }
                }

                MediaPlayer.Event.Paused -> {
                    _uiState.update { it.copy(isPlaying = false, isBuffering = false) }
                }

                MediaPlayer.Event.TimeChanged -> {
                    _uiState.update {
                        it.copy(
                            positionMs = event.timeChanged.coerceAtLeast(0L),
                            durationMs = mediaPlayer.length.coerceAtLeast(it.durationMs)
                        )
                    }
                }

                MediaPlayer.Event.LengthChanged -> {
                    _uiState.update { it.copy(durationMs = event.lengthChanged.coerceAtLeast(0L)) }
                }

                MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESDeleted, MediaPlayer.Event.ESSelected -> {
                    refreshTracks()
                }

                MediaPlayer.Event.EndReached -> {
                    if (isCurrentStreamLive && mediaPlayer.length <= 0L && tryScheduleLiveReconnect()) {
                        // Live IPTV server dropped connection — auto-reconnecting silently
                    } else {
                        _uiState.update { it.copy(isPlaying = false, isBuffering = false, isReconnecting = false, hasEnded = true) }
                    }
                }

                MediaPlayer.Event.EncounteredError -> {
                    if (isCurrentStreamLive && tryScheduleLiveReconnect()) {
                        // Live IPTV stream error — auto-reconnecting silently
                    } else {
                        _uiState.update {
                            it.copy(
                                isPlaying = false,
                                isBuffering = false,
                                isReconnecting = false,
                                errorMessage = "Playback failed. Check network connection or stream availability."
                            )
                        }
                    }
                }
            }
        }
    }

    fun attachView(videoLayout: VLCVideoLayout) {
        if (released) return
        if (attached) {
            mediaPlayer.detachViews()
        }
        attachedLayout = videoLayout
        mediaPlayer.attachViews(videoLayout, null, true, false)
        attached = true
        pendingPlayRequest?.let { (uri, subs, startMs) ->
            pendingPlayRequest = null
            playMedia(uri, subs, startMs)
        }
    }

    fun detachView() {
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
            val wasPaused = !mediaPlayer.isPlaying && resumePos > 0L
            playMedia(uri, lastSubtitles, resumePos)
            if (wasPaused) {
                mainHandler.postDelayed({ if (!released) pause() }, 350L)
            }
        }
    }

    private fun applyAudioEnhancement(enabled: Boolean) {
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
                mediaPlayer.setEqualizer(eq)
            } else {
                mediaPlayer.setEqualizer(null)
            }
        }
    }

    private fun cancelPendingReconnect() {
        reconnectRunnable?.let { mainHandler.removeCallbacks(it) }
        reconnectRunnable = null
    }

    private fun tryScheduleLiveReconnect(): Boolean {
        val uri = lastUriString ?: return false
        if (released || reconnectAttempts >= 3) return false
        reconnectAttempts++
        cancelPendingReconnect()
        _uiState.update {
            it.copy(
                isPlaying = false,
                isBuffering = true,
                isReconnecting = true,
                errorMessage = null
            )
        }
        val r = Runnable {
            if (!released && attached) {
                playMedia(uri, lastSubtitles, 0L, isRetry = true)
            }
        }
        reconnectRunnable = r
        mainHandler.postDelayed(r, 1200L * reconnectAttempts)
        return true
    }

    fun playMedia(
        uriString: String,
        sidecarSubtitles: List<NetworkFileItem>,
        startPositionMs: Long,
        isRetry: Boolean = false
    ) {
        if (released) return
        if (!attached) {
            pendingPlayRequest = Triple(uriString, sidecarSubtitles, startPositionMs)
            return
        }
        cancelPendingReconnect()
        if (!isRetry) {
            reconnectAttempts = 0
        }
        lastUriString = uriString
        lastSubtitles = sidecarSubtitles
        isCurrentStreamLive = uriString.startsWith("http://", ignoreCase = true) ||
            uriString.startsWith("https://", ignoreCase = true) ||
            uriString.startsWith("rtsp://", ignoreCase = true) ||
            uriString.startsWith("rtmp://", ignoreCase = true)
        pendingSeekMs = startPositionMs.coerceAtLeast(0L)

        _uiState.update {
            it.copy(
                isBuffering = true,
                isReconnecting = isRetry,
                bufferingPercent = 0f,
                positionMs = startPositionMs,
                durationMs = 0L,
                audioDelayMs = 0L,
                errorMessage = null,
                hasEnded = false
            )
        }
        runCatching { mediaPlayer.setAudioDelay(0L) }

        val s = currentSettings
        val media = Media(libVlc, Uri.parse(uriString))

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

        if (filters.isNotEmpty()) {
            media.addOption(":video-filter=${filters.joinToString(":")}")
            media.addOption(":no-mediacodec-dr")
            media.setHWDecoderEnabled(s.hwDecodingMode != HwDecodingMode.DISABLED, false)
        } else {
            when (s.hwDecodingMode) {
                HwDecodingMode.AUTO -> media.setHWDecoderEnabled(true, false)
                HwDecodingMode.FULL -> media.setHWDecoderEnabled(true, true)
                HwDecodingMode.DECODING_ONLY -> media.setHWDecoderEnabled(true, false)
                HwDecodingMode.DISABLED -> media.setHWDecoderEnabled(false, false)
            }
        }

        if (s.deinterlaceMode != DeinterlaceMode.AUTO) {
            media.addOption(":deinterlace=${s.deinterlaceMode.vlcValue}")
            if (s.deinterlaceMode == DeinterlaceMode.ON) {
                media.addOption(":deinterlace-mode=blend")
            }
        }

        if (isCurrentStreamLive) {
            val liveDelayMs = s.iptvBufferMs.coerceAtLeast(5000)
            media.addOption(":network-caching=${s.iptvBufferMs}")
            media.addOption(":adaptive-livedelay=$liveDelayMs")
            media.addOption(":adaptive-maxbuffer=30000")
            media.addOption(":adaptive-lowlatency=0")
        } else {
            media.addOption(":network-caching=${s.networkCacheMs}")
        }

        sidecarSubtitles.forEachIndexed { idx, sub ->
            media.addSlave(
                IMedia.Slave(
                    IMedia.Slave.Type.Subtitle,
                    if (idx == 0) 4 else 2,
                    sub.fullUri
                )
            )
        }

        applyAudioEnhancement(s.debandingEnabled)
        mediaPlayer.media = media
        media.release()
        mediaPlayer.play()
    }

    fun togglePlayPause() {
        if (released) return
        if (mediaPlayer.isPlaying) {
            mediaPlayer.pause()
        } else {
            mediaPlayer.play()
        }
    }

    fun play() {
        if (!released && !mediaPlayer.isPlaying) {
            mediaPlayer.play()
        }
    }

    fun pause() {
        if (!released && mediaPlayer.isPlaying) {
            mediaPlayer.pause()
        }
    }

    fun capturePreviewFrame(onCaptured: (ImageBitmap?) -> Unit) {
        if (released) {
            onCaptured(null)
            return
        }
        val layout = attachedLayout ?: run {
            onCaptured(null)
            return
        }
        val surfaceView = findVideoSurfaceView(layout) ?: run {
            onCaptured(null)
            return
        }
        if (!surfaceView.holder.surface.isValid || surfaceView.width <= 0 || surfaceView.height <= 0) {
            onCaptured(null)
            return
        }
        val bitmap = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        runCatching {
            PixelCopy.request(
                surfaceView,
                bitmap,
                { result ->
                    if (result == PixelCopy.SUCCESS) {
                        onCaptured(bitmap.asImageBitmap())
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

    private fun findVideoSurfaceView(view: View): SurfaceView? {
        if (view is SurfaceView && view.width > 0 && view.height > 0) {
            return view
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findVideoSurfaceView(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    fun seekBy(deltaMs: Long) {
        if (released) return
        val duration = mediaPlayer.length.coerceAtLeast(0L)
        val current = mediaPlayer.time.coerceAtLeast(0L)
        val target = (current + deltaMs).coerceIn(0L, if (duration > 0L) duration else Long.MAX_VALUE)
        mediaPlayer.setTime(target, true)
        _uiState.update { it.copy(positionMs = target) }
    }

    fun seekTo(positionMs: Long) {
        if (released) return
        val duration = mediaPlayer.length.coerceAtLeast(0L)
        val target = positionMs.coerceIn(0L, if (duration > 0L) duration else Long.MAX_VALUE)
        mediaPlayer.setTime(target, true)
        _uiState.update { it.copy(positionMs = target) }
    }

    fun setAudioTrack(trackId: Int) {
        if (released) return
        mediaPlayer.audioTrack = trackId
        _uiState.update { it.copy(selectedAudioTrackId = trackId) }
    }

    fun adjustAudioDelay(deltaMs: Long) {
        if (released) return
        val nextMs = (_uiState.value.audioDelayMs + deltaMs).coerceIn(-10_000L, 10_000L)
        mediaPlayer.setAudioDelay(nextMs * 1000L) // LibVLC uses microseconds
        _uiState.update { it.copy(audioDelayMs = nextMs) }
    }

    fun resetAudioDelay() {
        if (released) return
        mediaPlayer.setAudioDelay(0L)
        _uiState.update { it.copy(audioDelayMs = 0L) }
    }

    fun setSubtitleTrack(trackId: Int) {
        if (released) return
        mediaPlayer.spuTrack = trackId
        _uiState.update { it.copy(selectedSubtitleTrackId = trackId) }
    }

    fun cyclePlaybackRate() {
        if (released) return
        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val cur = _uiState.value.playbackRate
        val idx = speeds.indexOfFirst { kotlin.math.abs(it - cur) < 0.05f }
        val next = speeds[(idx + 1) % speeds.size]
        mediaPlayer.rate = next
        _uiState.update { it.copy(playbackRate = next) }
    }

    fun cycleScaleMode() {
        if (released) return
        val modes = AspectScaleMode.entries
        val next = modes[(_uiState.value.scaleMode.ordinal + 1) % modes.size]
        mediaPlayer.videoScale = next.vlcScale
        _uiState.update { it.copy(scaleMode = next) }
    }

    private fun refreshTracks() {
        if (released) return
        val audio = mediaPlayer.audioTracks?.map { TrackOption(it.id, it.name ?: "Track ${it.id}") } ?: emptyList()
        val subs = mediaPlayer.spuTracks?.map { TrackOption(it.id, it.name ?: "Subtitle ${it.id}") } ?: emptyList()
        val fps = runCatching {
            val vt = mediaPlayer.currentVideoTrack
            if (vt != null && vt.frameRateDen > 0 && vt.frameRateNum > 0) {
                vt.frameRateNum.toFloat() / vt.frameRateDen.toFloat()
            } else 0f
        }.getOrDefault(0f)
        _uiState.update {
            it.copy(
                audioTracks = audio,
                selectedAudioTrackId = mediaPlayer.audioTrack,
                subtitleTracks = subs,
                selectedSubtitleTrackId = mediaPlayer.spuTrack,
                videoFps = if (fps > 0f) fps else it.videoFps
            )
        }
    }

    fun currentPositionMs(): Long = if (released) 0L else mediaPlayer.time.coerceAtLeast(0L)
    fun currentDurationMs(): Long = if (released) 0L else mediaPlayer.length.coerceAtLeast(0L)

    fun release() {
        if (released) return
        released = true
        cancelPendingReconnect()
        // Clear listener, pause frame submission, and detach views immediately on main thread (<1ms)
        runCatching { mediaPlayer.setEventListener(null) }
        runCatching { if (mediaPlayer.isPlaying) mediaPlayer.pause() }
        if (attached) {
            runCatching { mediaPlayer.detachViews() }
            attached = false
        }
        attachedLayout = null

        // Run blocking LibVLC stop() & native release() on a background thread so
        // pressing Back from a stalled/weak IPTV stream NEVER freezes the UI!
        val mp = mediaPlayer
        val vlc = libVlc
        Thread({
            runCatching { mp.stop() }
            runCatching { mp.release() }
            runCatching { Dialog.setCallbacks(vlc, null) }
            runCatching { vlc.release() }
        }, "avp-vlc-release").apply {
            isDaemon = true
            start()
        }
    }
}
