package com.avp.tv.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.avp.tv.data.prefs.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

private const val EXO_TAG = "AVP_EXO_IPTV"

data class VideoQualityOption(
    val id: String,
    val label: String,
    val height: Int,
    val bitrate: Int,
    val trackGroup: TrackGroup?,
    val trackIndex: Int
)

data class ExoIptvUiState(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val isReconnecting: Boolean = false,
    val videoWidth: Int = 16,
    val videoHeight: Int = 9,
    val qualityOptions: List<VideoQualityOption> = emptyList(),
    val selectedQualityId: String = "AUTO",
    val activeQualityLabel: String = "Auto",
    val qualityNotice: String? = null,
    val errorMessage: String? = null,
    val shouldFallbackToVlc: Boolean = false
)

/**
 * Dedicated AndroidX Media3 ExoPlayer HLS engine for live IPTV streams.
 * Features conservative adaptive bitrate selection, automatic bitrate step-down
 * on repeated buffering, and a manual Quality/Bitrate selector.
 */
@OptIn(UnstableApi::class)
class ExoIptvController(
    context: Context,
    settings: AppSettings
) {
    private val player: ExoPlayer
    private val trackSelector: DefaultTrackSelector
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _uiState = MutableStateFlow(ExoIptvUiState())
    val uiState: StateFlow<ExoIptvUiState> = _uiState.asStateFlow()

    private var lastUrl: String? = null
    private var retryCount = 0
    private var retryRunnable: Runnable? = null
    private var hasPlayedOnce = false
    private val recentRebufferTimestamps = ArrayList<Long>()
    private var autoCapBitrate: Int = Int.MAX_VALUE

    @Volatile
    private var released = false

    init {
        val playbackBuf = settings.iptvBufferMs.coerceIn(2000, 15000)
        val rebufferBuf = (playbackBuf * 2).coerceIn(4000, 20000)
        val minBuf = maxOf(15_000, rebufferBuf + 5_000)
        val maxBuf = maxOf(50_000, minBuf + 25_000)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                minBuf,
                maxBuf,
                playbackBuf,
                rebufferBuf
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(15_000)
            .setUserAgent("AVP-TV/1.0 (Linux; Android TV)")

        // Conservative adaptive bitrate: step DOWN fast (5s), step UP cautiously (25s), 65% bandwidth safety margin
        val adaptiveFactory = AdaptiveTrackSelection.Factory(
            25_000,
            5_000,
            25_000,
            0.65f
        )
        trackSelector = DefaultTrackSelector(context.applicationContext, adaptiveFactory)

        player = ExoPlayer.Builder(context.applicationContext)
            .setLoadControl(loadControl)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()

        player.playWhenReady = true

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (released) return
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        if (hasPlayedOnce) {
                            onMidPlaybackRebuffer()
                        }
                        _uiState.update { it.copy(isBuffering = true, errorMessage = null) }
                    }
                    Player.STATE_READY -> {
                        hasPlayedOnce = true
                        retryCount = 0
                        cancelRetry()
                        _uiState.update {
                            it.copy(
                                isBuffering = false,
                                isReconnecting = false,
                                isPlaying = player.isPlaying,
                                errorMessage = null
                            )
                        }
                    }
                    Player.STATE_ENDED -> {
                        scheduleRetry()
                    }
                    Player.STATE_IDLE -> {}
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (released) return
                _uiState.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (released || videoSize.width <= 0 || videoSize.height <= 0) return
                _uiState.update { state ->
                    val label = if (state.selectedQualityId == "AUTO") {
                        "Auto (${videoSize.height}p)"
                    } else {
                        state.activeQualityLabel
                    }
                    state.copy(
                        videoWidth = videoSize.width,
                        videoHeight = videoSize.height,
                        activeQualityLabel = label
                    )
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (released) return
                val options = ArrayList<VideoQualityOption>()
                var activeLabel = _uiState.value.activeQualityLabel

                for (group in tracks.groups) {
                    if (group.type != C.TRACK_TYPE_VIDEO) continue
                    val mediaGroup = group.mediaTrackGroup
                    for (i in 0 until group.length) {
                        if (!group.isTrackSupported(i)) continue
                        val fmt = group.getTrackFormat(i)
                        val h = fmt.height
                        val br = fmt.bitrate
                        val resStr = if (h > 0) "${h}p" else "Stream ${i + 1}"
                        val brStr = formatBitrate(br)
                        val label = if (brStr.isNotEmpty()) "$resStr  •  $brStr" else resStr
                        val id = "v_${mediaGroup.id}_$i"
                        options.add(
                            VideoQualityOption(
                                id = id,
                                label = label,
                                height = h,
                                bitrate = br,
                                trackGroup = mediaGroup,
                                trackIndex = i
                            )
                        )
                        if (group.isTrackSelected(i)) {
                            activeLabel = if (_uiState.value.selectedQualityId == "AUTO") {
                                "Auto ($resStr)"
                            } else {
                                resStr
                            }
                        }
                    }
                }

                // Sort highest quality -> lowest quality, deduplicating identical labels
                val sorted = options
                    .sortedWith(compareByDescending<VideoQualityOption> { it.height }.thenByDescending { it.bitrate })
                    .distinctBy { it.label }

                _uiState.update {
                    it.copy(
                        qualityOptions = sorted,
                        activeQualityLabel = activeLabel
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (released) return
                Log.w(EXO_TAG, "ExoPlayer error (${error.errorCodeName}): ${error.message}")
                val isDecoderOrFormatError =
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                        error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                        error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED

                if (isDecoderOrFormatError) {
                    _uiState.update { it.copy(shouldFallbackToVlc = true, isBuffering = false) }
                } else if (!scheduleRetry()) {
                    _uiState.update {
                        it.copy(
                            isBuffering = false,
                            isReconnecting = false,
                            errorMessage = "Stream unavailable (${error.errorCodeName})"
                        )
                    }
                }
            }
        })
    }

    private fun onMidPlaybackRebuffer() {
        val state = _uiState.value
        if (state.selectedQualityId != "AUTO" || state.qualityOptions.size < 2) return

        val now = System.currentTimeMillis()
        recentRebufferTimestamps.removeAll { now - it > 25_000L }
        recentRebufferTimestamps.add(now)

        // If the stream re-buffers 2+ times within 25 seconds, automatically dial down bitrate!
        if (recentRebufferTimestamps.size >= 2) {
            recentRebufferTimestamps.clear()
            val curHeight = state.videoHeight
            // Pick the next lower quality variant below current height or current cap
            val lower = state.qualityOptions.firstOrNull { opt ->
                val br = if (opt.bitrate > 0) opt.bitrate else Int.MAX_VALUE
                (curHeight > 0 && opt.height in 1 until curHeight) ||
                    (autoCapBitrate != Int.MAX_VALUE && br < autoCapBitrate)
            } ?: state.qualityOptions.lastOrNull()

            if (lower != null) {
                val capBr = if (lower.bitrate > 0) lower.bitrate else Int.MAX_VALUE
                autoCapBitrate = capBr
                val paramsBuilder = trackSelector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                if (lower.height > 0) {
                    paramsBuilder.setMaxVideoSize(Int.MAX_VALUE, lower.height)
                }
                if (capBr != Int.MAX_VALUE) {
                    paramsBuilder.setMaxVideoBitrate(capBr)
                }
                trackSelector.setParameters(paramsBuilder)
                Log.d(EXO_TAG, "Auto-stepped down IPTV quality to ${lower.label} due to buffering")
                _uiState.update {
                    it.copy(
                        qualityNotice = "Auto-lowered quality to ${lower.label} to reduce buffering"
                    )
                }
            }
        }
    }

    fun selectQuality(optionId: String) {
        if (released) return
        recentRebufferTimestamps.clear()

        if (optionId == "AUTO") {
            autoCapBitrate = Int.MAX_VALUE
            trackSelector.setParameters(
                trackSelector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                    .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                    .setMaxVideoBitrate(Int.MAX_VALUE)
            )
            _uiState.update {
                it.copy(
                    selectedQualityId = "AUTO",
                    activeQualityLabel = "Auto",
                    qualityNotice = "Quality set to Auto"
                )
            }
            return
        }

        val option = _uiState.value.qualityOptions.firstOrNull { it.id == optionId } ?: return
        val group = option.trackGroup ?: return
        val paramsBuilder = trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
            .setMaxVideoBitrate(Int.MAX_VALUE)
            .setOverrideForType(TrackSelectionOverride(group, option.trackIndex))
        trackSelector.setParameters(paramsBuilder)

        val shortLabel = if (option.height > 0) "${option.height}p" else option.label
        _uiState.update {
            it.copy(
                selectedQualityId = option.id,
                activeQualityLabel = shortLabel,
                qualityNotice = "Locked quality to ${option.label}"
            )
        }
    }

    fun clearQualityNotice() {
        _uiState.update { it.copy(qualityNotice = null) }
    }

    fun attachSurfaceView(surfaceView: SurfaceView) {
        if (!released) {
            player.setVideoSurfaceView(surfaceView)
        }
    }

    fun detachSurfaceView(surfaceView: SurfaceView) {
        if (!released) {
            player.clearVideoSurfaceView(surfaceView)
        }
    }

    fun playUrl(url: String) {
        if (released) return
        cancelRetry()
        retryCount = 0
        hasPlayedOnce = false
        recentRebufferTimestamps.clear()
        autoCapBitrate = Int.MAX_VALUE
        lastUrl = url

        // Reset quality selection to Auto for each new channel
        trackSelector.setParameters(
            trackSelector.buildUponParameters()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                .setMaxVideoBitrate(Int.MAX_VALUE)
        )

        _uiState.update {
            it.copy(
                isBuffering = true,
                isReconnecting = false,
                qualityOptions = emptyList(),
                selectedQualityId = "AUTO",
                activeQualityLabel = "Auto",
                qualityNotice = null,
                errorMessage = null,
                shouldFallbackToVlc = false
            )
        }
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.play()
    }

    fun togglePlayPause() {
        if (released) return
        if (player.isPlaying) {
            player.pause()
        } else {
            player.play()
        }
    }

    fun play() {
        if (!released) player.play()
    }

    fun pause() {
        if (!released) player.pause()
    }

    private fun cancelRetry() {
        retryRunnable?.let { mainHandler.removeCallbacks(it) }
        retryRunnable = null
    }

    private fun scheduleRetry(): Boolean {
        val url = lastUrl ?: return false
        if (released || retryCount >= 3) return false
        retryCount++
        cancelRetry()
        _uiState.update { it.copy(isBuffering = true, isReconnecting = true, errorMessage = null) }
        val r = Runnable {
            if (!released) {
                player.setMediaItem(MediaItem.fromUri(url))
                player.prepare()
                player.play()
            }
        }
        retryRunnable = r
        mainHandler.postDelayed(r, 1200L * retryCount)
        return true
    }

    private fun formatBitrate(bps: Int): String {
        if (bps <= 0) return ""
        return if (bps >= 1_000_000) {
            String.format(Locale.US, "%.1f Mbps", bps / 1_000_000f)
        } else {
            "${bps / 1000} kbps"
        }
    }

    fun release() {
        if (released) return
        released = true
        cancelRetry()
        runCatching { player.release() }
    }
}
