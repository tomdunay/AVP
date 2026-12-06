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

    fun applyForVideoFps(activity: Activity?, videoFps: Float): Float? {
        if (activity == null || videoFps < 10f || videoFps > 120f) return null
        val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display
        } else {
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay
        } ?: return null

        val currentMode = display.mode
        val supported = display.supportedModes.filter {
            it.physicalWidth == currentMode.physicalWidth &&
                it.physicalHeight == currentMode.physicalHeight
        }
        if (supported.isEmpty()) return null

        // Prefer exact match (e.g., 23.976Hz) or clean 2x multiple (e.g., 47.95Hz / 48Hz / 50Hz)
        val best = supported.minByOrNull { mode ->
            val r = mode.refreshRate
            val directDiff = abs(r - videoFps)
            val doubleDiff = abs(r - videoFps * 2f) + 0.15f
            minOf(directDiff, doubleDiff)
        } ?: return null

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
