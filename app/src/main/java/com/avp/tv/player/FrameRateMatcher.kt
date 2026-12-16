package com.avp.tv.player

import android.app.Activity
import android.os.Build
import android.util.Log
import kotlin.math.abs

private const val FPS_TAG = "AVP_FPS"

/**
 * Matches the Android TV HDMI display refresh rate to the video's native frame rate
 * (e.g. 23.976Hz / 24Hz / 50Hz / 60Hz) to eliminate judder, and cleanly restores the
 * system default display mode on exit.
 */
object FrameRateMatcher {

    internal fun matchesRefreshRate(rate: Float, fps: Float): Boolean =
        fps in 10f..120f && (1..5).any { abs(rate - fps * it) <= 0.5f }

    fun applyForVideoFps(activity: Activity?, videoFps: Float): Float? {
        if (activity == null || videoFps < 10f || videoFps > 120f) return null
        val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display
        } else {
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay
        } ?: return null

        val currentMode = display.mode
        // Avoid an HDMI resync when the active mode already gives an even cadence.
        if (matchesRefreshRate(currentMode.refreshRate, videoFps)) return currentMode.refreshRate
        val supported = display.supportedModes.filter {
            it.physicalWidth == currentMode.physicalWidth &&
                it.physicalHeight == currentMode.physicalHeight
        }
        if (supported.isEmpty()) return null

        // Prefer exact match (1x) or clean integer multiple (2x..5x, e.g. 23.976fps -> 23.976Hz / 47.95Hz / 120Hz)
        // and refuse to switch if no mode is within 0.5Hz of an integer multiple (prevents 24fps -> 50Hz judder).
        val bestMatch = supported.mapNotNull { mode ->
            val r = mode.refreshRate
            val (bestRawDiff, bestScore) = (1..5).map { k ->
                val raw = abs(r - videoFps * k)
                raw to (raw + (k - 1) * 0.05f)
            }.minBy { it.second }
            if (bestRawDiff <= 0.5f) mode to bestScore else null
        }.minByOrNull { it.second }?.first ?: return null

        val best = bestMatch

        if (best.modeId != currentMode.modeId) {
            Log.d(FPS_TAG, "Switching TV refresh rate: ${currentMode.refreshRate}Hz -> ${best.refreshRate}Hz for ${videoFps}fps video")
            val params = activity.window.attributes
            params.preferredDisplayModeId = best.modeId
            activity.window.attributes = params
        }
        return best.refreshRate
    }

    fun resetToDefault(activity: Activity?) {
        if (activity == null) return
        val params = activity.window.attributes
        if (params.preferredDisplayModeId != 0) {
            params.preferredDisplayModeId = 0
            activity.window.attributes = params
            Log.d(FPS_TAG, "Restored TV default display mode")
        }
    }
}
