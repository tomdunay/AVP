package com.avp.tv.player

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.avp.tv.R
import com.avp.tv.i18n.str
import org.videolan.libvlc.MediaPlayer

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

enum class AspectScaleMode(@param:StringRes val labelRes: Int, val vlcScale: MediaPlayer.ScaleType) {
    AUTO(R.string.scale_auto, MediaPlayer.ScaleType.SURFACE_BEST_FIT),
    BEST_FIT(R.string.scale_best_fit, MediaPlayer.ScaleType.SURFACE_BEST_FIT),
    FIT_SCREEN(R.string.scale_fit_screen, MediaPlayer.ScaleType.SURFACE_FIT_SCREEN),
    FILL(R.string.scale_fill, MediaPlayer.ScaleType.SURFACE_FILL),
    RATIO_16_9(R.string.scale_ratio_16_9, MediaPlayer.ScaleType.SURFACE_16_9),
    RATIO_4_3(R.string.scale_ratio_4_3, MediaPlayer.ScaleType.SURFACE_4_3),
    ORIGINAL(R.string.scale_original, MediaPlayer.ScaleType.SURFACE_ORIGINAL);

    val label: String get() = str(labelRes)
}

enum class AdaptiveQualityTier(val maxHeight: Int, val maxBwKbps: Int, val label: String) {
    AUTO(0, 0, ""),
    CAP_1080P(1080, 5000, "1080p"),
    CAP_720P(720, 2500, "720p"),
    CAP_480P(480, 1200, "480p"),
    CAP_360P(360, 600, "360p");

    /** Start live streams at the highest available bitrate (within the active cap), dropping to lowest at 360p. */
    val vlcAdaptiveLogic: String
        get() = if (this == CAP_360P) "lowest" else "highest"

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
    val reconnectLimit: Int = 3,
    val bufferingPercent: Float = 0f,
    val durationMs: Long = 0L,
    val playbackRate: Float = 1.0f,
    val scaleMode: AspectScaleMode = AspectScaleMode.AUTO,
    val autoDetectedScaleLabel: String? = null,
    val autoZoomFactor: Float = 1f,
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
