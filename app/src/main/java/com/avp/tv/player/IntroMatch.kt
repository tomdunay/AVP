package com.avp.tv.player

import com.avp.tv.ui.browser.Episodes
import java.util.UUID

internal data class Intro(val start: Long, val end: Long) {
    fun available(position: Long, duration: Long) =
        start >= 0 && position in start until end - 1500 && end < duration - 1000
}

private val introTitle = Regex(
    """(?i)^(?:(?:chapter\s*)?\d+[. :_-]*)?(?:intro(?:duction)?|opening(?: credits| theme| song| titles)?|theme (?:song|music)|title sequence|main titles|op(?:\s*\d+)?)$"""
)

internal fun chapterIntro(chapters: List<Pair<Long, String>>): Intro? =
    chapters.zipWithNext().firstNotNullOfOrNull { (a, b) ->
        if (a.first in 0..600000 && b.first - a.first in 5000..240000 && introTitle.matches(a.second.trim()))
            Intro(a.first, b.first) else null
    }

internal fun seasonKey(uri: String, name: String, path: String): String? {
    val episode = Episodes.parse(name, path) ?: return null
    val folder = uri.substringBeforeLast('/').replace(Regex("://[^/]*@"), "://")
    val key = folder + "/" + episode.group.lowercase()
    return UUID.nameUUIDFromBytes(key.toByteArray()).toString()
}

// Each half second becomes a 32-bit description of changes in the energy of
// neighboring frequency bands and changes since the preceding half second.
internal class IntroSpectrum {
    private val bands = intArrayOf(1, 3, 5, 7, 10, 13, 17, 22, 28, 35, 44, 55, 69, 86, 107, 134, 167, 210)
    private val energy = IntArray(17)
    private val previous = IntArray(17)
    private var samples = 0

    fun add(fft: ByteArray) {
        for (i in energy.indices) {
            var total = 0
            for (bin in bands[i] until bands[i + 1]) {
                val re = fft[2 * bin].toInt()
                val im = fft[2 * bin + 1].toInt()
                total += re * re + im * im
            }
            energy[i] += total / (bands[i + 1] - bands[i])
        }
        samples++
    }

    fun finish(): Int {
        var bits = 0
        if (samples > 0) for (i in energy.indices) energy[i] /= samples
        if (samples >= 3 && energy.sum() > 20 && previous.sum() > 20) {
            for (i in 0..15) {
                val delta = energy[i] - energy[i + 1]
                if (delta > 0) bits = bits or (1 shl i)
                if (delta > previous[i] - previous[i + 1]) bits = bits or (1 shl (16 + i))
            }
        }
        for (i in energy.indices) previous[i] = if (samples >= 3) energy[i] else 0
        energy.fill(0)
        samples = 0
        return bits
    }
}

internal object IntroMatch {
    const val FRAMES = 480
    private const val WINDOW = 24

    // Check a 12-second window, requiring a changing signal. Missing frames,
    // silence, stationary tones and short incidental matches are not evidence.
    private fun matches(a: IntArray, i: Int, b: IntArray, j: Int): Boolean {
        var valid = 0
        var errors = 0
        var movement = 0
        for (k in 0 until WINDOW) {
            val x = a[i + k]
            val y = b[j + k]
            if (x == 0 || y == 0) continue
            valid++
            errors += Integer.bitCount(x xor y)
            if (k > 0 && a[i + k - 1] != 0) movement += Integer.bitCount(x xor a[i + k - 1])
            if (errors > WINDOW * 8) return false
        }
        return valid >= 21 && errors <= valid * 8 && movement > valid * 5
    }

    // Slide one episode past the other. The same theme may follow a different cold open.
    fun learn(a: IntArray, b: IntArray): IntArray? {
        var longest = 0
        var start = 0
        for (offset in WINDOW - a.size..b.size - WINDOW) {
            var run = 0
            for (i in maxOf(0, -offset)..minOf(a.size, b.size - offset) - WINDOW step 2) {
                if (matches(a, i, b, i + offset)) {
                    run = if (run == 0) WINDOW else run + 2
                    if (run > longest) {
                        longest = run
                        start = i + WINDOW - run
                    }
                } else run = 0
            }
        }
        // Trim the edges where the window can include unrelated dialogue.
        return if (longest in 36..370) a.copyOfRange(start + 4, start + longest - 5) else null
    }

    fun recognize(theme: IntArray, playing: IntArray, count: Int): Intro? {
        if (count < WINDOW || count > playing.size) return null
        for (i in 0..minOf(8, theme.size - WINDOW)) {
            if (matches(theme, i, playing, count - WINDOW)) {
                val start = (count - WINDOW - i).coerceAtLeast(0) * 500L
                return Intro(start, start + theme.size * 500L)
            }
        }
        return null
    }
}
