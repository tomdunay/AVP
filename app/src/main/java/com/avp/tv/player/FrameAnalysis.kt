package com.avp.tv.player

import com.avp.tv.R
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import kotlinx.coroutines.flow.map
import kotlin.math.abs

internal enum class BarVerdict {
    TOO_DARK,
    CROP_TO_FIT,
    FULL_FRAME
}

/**
 * Fast (<1ms) Stage 2 pixel analysis on a 160x90 frame to detect burned-in black bars
 * (letterboxed, pillarboxed, or windowboxed) while ignoring dark/fade-in scenes.
 */
internal fun analyzeFrameBlackBars(bitmap: Bitmap, reusableBuffer: IntArray? = null): BarVerdict {
    val w = bitmap.width
    val h = bitmap.height
    if (w < 32 || h < 32) return BarVerdict.TOO_DARK

    val needed = w * h
    val pixels = if (reusableBuffer != null && reusableBuffer.size >= needed) reusableBuffer else IntArray(needed)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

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
        return BarVerdict.TOO_DARK
    }

    val blackThreshold = 18
    fun isBlackRow(y: Int): Boolean {
        val rowOff = y * w
        var nonBlack = 0
        val maxAllowed = (w * 0.05f).toInt().coerceAtLeast(1)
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
        val maxAllowed = (h * 0.05f).toInt().coerceAtLeast(1)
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

    val symmetricVert = topFrac >= 0.08f && bottomFrac >= 0.08f && abs(topFrac - bottomFrac) <= 0.05f
    val symmetricHoriz = leftFrac >= 0.10f && rightFrac >= 0.10f && abs(leftFrac - rightFrac) <= 0.05f
    val windowBoxed = topFrac >= 0.07f && bottomFrac >= 0.07f && leftFrac >= 0.07f && rightFrac >= 0.07f

    return if (windowBoxed || symmetricVert || symmetricHoriz) {
        BarVerdict.CROP_TO_FIT
    } else {
        BarVerdict.FULL_FRAME
    }
}
