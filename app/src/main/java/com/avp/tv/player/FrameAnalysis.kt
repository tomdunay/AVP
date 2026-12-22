package com.avp.tv.player

import android.graphics.Bitmap
import kotlin.math.abs

internal enum class BarVerdict {
    TOO_DARK,
    WINDOWBOX_ZOOM,
    CROP_TO_FIT,
    FULL_FRAME
}

internal data class FrameBarAnalysis(
    val verdict: BarVerdict,
    val widthFraction: Float = 1f,
    val heightFraction: Float = 1f
) {
    val zoomFactor: Float get() = zoomFor(1f, 1f)

    // PixelCopy sees only the video surface. VLC may already be adding a second
    // pair of bars outside it, e.g. widescreen content in a 4:3 broadcast.
    fun zoomFor(surfaceWidth: Float, surfaceHeight: Float): Float {
        if (verdict == BarVerdict.FULL_FRAME || verdict == BarVerdict.TOO_DARK) return 1f
        val extent = maxOf(widthFraction * surfaceWidth, heightFraction * surfaceHeight)
        return if (extent in 0.01f..0.97f) (1f / extent).coerceAtMost(2.2f) else 1f
    }
}

/**
 * Pure pixel-buffer black bar detector so both on-device PixelCopy and JVM unit tests share
 * the exact same logic.
 */
internal fun analyzePixelsBlackBars(pixels: IntArray, w: Int, h: Int): FrameBarAnalysis {
    if (w < 32 || h < 32 || pixels.size < w * h) return FrameBarAnalysis(BarVerdict.TOO_DARK)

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
        return FrameBarAnalysis(BarVerdict.TOO_DARK)
    }

    // Inspect the central band of each edge. A corner station logo or a few
    // noisy pixels should not make an entire border disappear.
    fun border(depth: Int, span: Int, start: Int, inward: Int, along: Int): Int {
        var consecutive = 0
        for (d in 0 until depth / 3) {
            var lit = 0
            val base = start + d * inward
            for (i in span / 5 until span - span / 5) {
                if (luma(pixels[base + i * along]) > 24 && ++lit > span / 14) break
            }
            if (lit > span / 14) {
                if (++consecutive == 2) return d - 1
            } else consecutive = 0
        }
        // No clear boundary. Do not zoom into a spotlight or a fade.
        return -1
    }
    val top = border(h, w, 0, w, 1)
    val bottom = border(h, w, (h - 1) * w, -w, 1)
    val left = border(w, h, 0, 1, w)
    val right = border(w, h, w - 1, -1, w)
    if (minOf(top, bottom, left, right) < 0) return FrameBarAnalysis(BarVerdict.TOO_DARK)

    fun active(a: Int, b: Int, size: Int): Float {
        val margin = minOf(a, b)
        if (margin < size * .035f || abs(a - b) > size * .05f) return 1f
        // A centered transform must respect the smaller margin to avoid cutting into the picture.
        return 1f - 2f * margin / size
    }
    val width = active(left, right, w)
    val height = active(top, bottom, h)
    val verdict = when {
        width < 1f && height < 1f -> BarVerdict.WINDOWBOX_ZOOM
        width < 1f || height < 1f -> BarVerdict.CROP_TO_FIT
        else -> BarVerdict.FULL_FRAME
    }
    return FrameBarAnalysis(verdict, width, height)
}

/**
 * Fast (<1ms) Stage 2 pixel analysis on a 160x90 frame to detect burned-in black bars
 * (letterboxed, pillarboxed, or windowboxed) while ignoring dark/fade-in scenes.
 */
internal fun analyzeFrameBlackBars(bitmap: Bitmap, reusableBuffer: IntArray? = null): FrameBarAnalysis {
    val w = bitmap.width
    val h = bitmap.height
    if (w < 32 || h < 32) return FrameBarAnalysis(BarVerdict.TOO_DARK)

    val needed = w * h
    val pixels = if (reusableBuffer != null && reusableBuffer.size >= needed) reusableBuffer else IntArray(needed)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    return analyzePixelsBlackBars(pixels, w, h)
}

internal fun matchingZoom(a: Float?, b: Float?): Float? =
    if (a != null && b != null && abs(a - b) <= .045f) minOf(a, b) else null
