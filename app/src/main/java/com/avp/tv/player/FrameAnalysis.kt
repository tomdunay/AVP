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
    val zoomFactor: Float = 1f
)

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

    // Slightly above limited-range black (16) to tolerate compression noise in burned-in bars.
    val blackThreshold = 22
    fun isBlackRow(y: Int): Boolean {
        val rowOff = y * w
        var nonBlack = 0
        val maxAllowed = (w * 0.06f).toInt().coerceAtLeast(1)
        for (x in 0 until w) {
            if (luma(pixels[rowOff + x]) > blackThreshold) {
                nonBlack++
                if (nonBlack > maxAllowed) return false
            }
        }
        return true
    }

    fun isBlackCol(x: Int): Boolean {
        var nonBlack = 0
        val maxAllowed = (h * 0.06f).toInt().coerceAtLeast(1)
        for (y in 0 until h) {
            if (luma(pixels[y * w + x]) > blackThreshold) {
                nonBlack++
                if (nonBlack > maxAllowed) return false
            }
        }
        return true
    }

    var top = 0
    while (top < h / 3 && isBlackRow(top)) top++
    var bottom = 0
    while (bottom < h / 3 && isBlackRow(h - 1 - bottom)) bottom++

    var left = 0
    while (left < w / 3 && isBlackCol(left)) left++
    var right = 0
    while (right < w / 3 && isBlackCol(w - 1 - right)) right++

    val topFrac = top.toFloat() / h.toFloat()
    val bottomFrac = bottom.toFloat() / h.toFloat()
    val leftFrac = left.toFloat() / w.toFloat()
    val rightFrac = right.toFloat() / w.toFloat()

    val windowBoxed = topFrac >= 0.06f && bottomFrac >= 0.06f && leftFrac >= 0.06f && rightFrac >= 0.06f
    if (windowBoxed) {
        val vertActive = (1f - topFrac - bottomFrac).coerceAtLeast(0.40f)
        val horizActive = (1f - leftFrac - rightFrac).coerceAtLeast(0.40f)
        // Uniform zoom removes black margins on all 4 sides without clipping active content.
        val zoom = (minOf(1f / vertActive, 1f / horizActive) * 0.98f).coerceIn(1.10f, 2.20f)
        return FrameBarAnalysis(BarVerdict.WINDOWBOX_ZOOM, zoomFactor = zoom)
    }

    val symmetricVert = topFrac >= 0.08f && bottomFrac >= 0.08f && abs(topFrac - bottomFrac) <= 0.05f
    val symmetricHoriz = leftFrac >= 0.10f && rightFrac >= 0.10f && abs(leftFrac - rightFrac) <= 0.05f

    return if (symmetricVert || symmetricHoriz) {
        FrameBarAnalysis(BarVerdict.CROP_TO_FIT)
    } else {
        FrameBarAnalysis(BarVerdict.FULL_FRAME)
    }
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
