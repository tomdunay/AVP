package com.avp.tv.player

/** Cache changes take effect on the next media open. Never shrink a configured floor. */
internal class StreamRecovery {
    private var extraMs = 0
    var software = false
        private set
    private var stalls = 0

    fun open(retry: Boolean) {
        if (!retry) {
            software = false
            extraMs = (extraMs - 500).coerceAtLeast(0)
        }
        stalls = 0
    }

    fun cache(base: Int) = base + extraMs
    fun stall() {
        if (++stalls % 2 == 0) increaseCache()
    }
    fun increaseCache() { extraMs = (extraMs + 1000).coerceAtMost(4000) }

    fun recoverDecoder(enabled: Boolean): Boolean {
        if (!enabled || software) return false
        software = true
        return true
    }
}

data class PlaybackMetrics(
    val bitrateMbps: Float = 0f,
    val displayed: Int = 0,
    val dropped: Int = 0,
    val chapters: List<Pair<Long, String>> = emptyList()
)

internal fun introTarget(position: Long, duration: Long, chapters: List<Pair<Long, String>>): Long {
    val next = chapters.firstOrNull { it.first > position + 1000 }?.first
    val target = next?.takeIf { it - position <= 180000 } ?: (position + 90000)
    return target.coerceAtMost((duration - 1000).coerceAtLeast(position))
}

/** Require both a frozen timeline and a frozen video counter before reconnecting. */
internal class LiveProgress {
    private var previousPosition = -1L
    private var previousFrames = -1
    private var unchangedSince = 0L

    fun frozen(now: Long, position: Long, frames: Int): Boolean {
        if (position != previousPosition || frames != previousFrames || frames <= 0) {
            previousPosition = position
            previousFrames = frames
            unchangedSince = now
            return false
        }
        return now - unchangedSince >= 15000L
    }
}
