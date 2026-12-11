package com.avp.tv.player

import android.content.Context
import android.os.Build
import android.widget.FrameLayout
import org.videolan.libvlc.util.VLCVideoLayout

/**
 * Holds LibVLC's [VLCVideoLayout] on Android 8.1 and older, where PlayerScreen's WindowVideoHost puts it
 * in the window behind Compose rather than inside an AndroidView.
 *
 * LibVLC resizes its video and subtitle views from inside the layout pass (setLayoutParams in
 * onAttachedToWindow and in a layout-change listener). Inside a Compose AndroidView on Android 7
 * (Fire OS 6 sticks), those layout requests travel up into Compose and the window stops drawing
 * for good: the controls freeze, IPTV video never gets a size, and the app looks hung.
 *
 * This frame is always exactly the size Compose gives it, so it keeps its children's layout
 * requests to itself and re-lays them out on the next loop instead of asking Compose to.
 */
class VideoLayoutBoundary(context: Context) : FrameLayout(context) {

    val videoLayout = VLCVideoLayout(context)

    // Null while FrameLayout's constructor runs (it calls requestLayout before this is set)
    private var relayout: Runnable? = Runnable {
        relayoutPosted = false
        if (width > 0 && height > 0) {
            forceLayout()
            measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            )
            layout(left, top, right, bottom)
        }
    }
    private var relayoutPosted = false

    init {
        addView(videoLayout, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun requestLayout() {
        val task = relayout
        // Let the parent re-measure us before first layout or whenever our LayoutParams size changes
        // (e.g. entering/exiting PiP via WindowVideoHost's onGloballyPositioned).
        val lp = layoutParams
        val sizeChanged = lp != null && (
            (lp.width > 0 && lp.width != width) ||
                (lp.height > 0 && lp.height != height)
            )
        if (task == null || width == 0 || height == 0 || !isAttachedToWindow || sizeChanged) {
            super.requestLayout()
            return
        }
        if (!relayoutPosted) {
            relayoutPosted = true
            post(task)
        }
    }

    override fun onDetachedFromWindow() {
        relayout?.let { removeCallbacks(it) }
        relayoutPosted = false
        super.onDetachedFromWindow()
    }

    companion object {
        /** Android 9+ handles LibVLC's layout requests inside Compose correctly. */
        val needed: Boolean get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.P
    }
}
