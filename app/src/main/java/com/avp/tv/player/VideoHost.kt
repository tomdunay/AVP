package com.avp.tv.player

import android.app.Activity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.avp.tv.R
import kotlin.math.roundToInt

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
internal fun WindowVideoHost(activity: Activity, controller: VlcPlayerController, isPipMode: Boolean, zoom: Float) {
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
        root.addView(host, 0, FrameLayout.LayoutParams(0, 0))
        controller.attachView(host.videoLayout)
        onDispose {
            controller.detachView(host.videoLayout)
            root.removeView(host)
        }
    }
    androidx.compose.runtime.SideEffect { host.videoLayout.applyVideoZoom(zoom) }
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

internal fun applySurfaceOverlayMode(view: View, mediaOverlay: Boolean) {
    // Only adjust the video SurfaceView; never touch LibVLC's surface_subtitles which must stay
    // above surface_video (setZOrderMediaOverlay(true)) so subtitles aren't obscured behind video.
    val videoSurface = view.findViewById<View>(org.videolan.R.id.surface_video) as? SurfaceView
    if (videoSurface != null) {
        videoSurface.setZOrderMediaOverlay(mediaOverlay)
        videoSurface.setZOrderOnTop(false)
    }
}

// Android 7+ synchronizes SurfaceView geometry with its view hierarchy. Scale only
// the video host around its center, leaving the HUD and its touch targets in place.
internal fun View.applyVideoZoom(zoom: Float) {
    scaleX = zoom
    scaleY = zoom
}
