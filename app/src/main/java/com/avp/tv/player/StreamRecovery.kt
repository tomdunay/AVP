package com.avp.tv.player

import kotlin.math.abs

/** What to do when VLC reports that a video stopped. */
internal enum class StopAction { FINISHED, RECONNECT, SOFTWARE_DECODER, GIVE_UP }

/** Cache changes take effect on the next media open. Never shrink a configured floor. */
internal class StreamRecovery {
    /** VLC found tracks since the last open, so the source itself was reachable. */
    private var opened = false
    /** The picture or sound moved since the last open. */
    private var advanced = false
    /** This item has played at some point, so it is worth waiting for. */
    private var hasPlayed = false
    private var earlyEndAt = -1L
    private var earlyEnds = 0

    private var extraMs = 0
    var software = false
        private set
    private var stalls = 0

    fun open(retry: Boolean) {
        opened = false
        advanced = false
        if (!retry) {
            software = false
            hasPlayed = false
            earlyEndAt = -1L
            earlyEnds = 0
            extraMs = (extraMs - 500).coerceAtLeast(0)
        }
        stalls = 0
    }

    fun cache(base: Int) = base + extraMs
    fun stall() {
        if (++stalls % 2 == 0) increaseCache()
    }
    fun increaseCache() { extraMs = (extraMs + 1000).coerceAtMost(4000) }

    fun onOpened() { opened = true }
    fun onAdvanced() {
        advanced = true
        hasPlayed = true
    }

    /** Retry chosen by the user: the earlier failure may have been the network, so try hardware again. */
    fun startOver() { software = false }

    /** A channel or file that was playing gets about a minute; one that never started fails quickly. */
    fun maxAttempts(live: Boolean): Int = if (hasPlayed) 12 else if (live) 3 else 2

    /**
     * VLC reports a dropped connection to a file the same way as its end. Only the last seconds
     * count as finished, unless the file keeps stopping at one place: then its length is wrong.
     */
    fun onEnd(position: Long, duration: Long, remote: Boolean): StopAction {
        if (!remote || duration <= 0L || duration - position <= END_MARGIN_MS) return StopAction.FINISHED
        if (opened && earlyEndAt >= 0L && abs(position - earlyEndAt) <= SAME_PLACE_MS) earlyEnds++
        else if (opened) earlyEnds = 1
        if (opened) earlyEndAt = position
        return if (earlyEnds >= 3) StopAction.FINISHED else StopAction.RECONNECT
    }

    /** Software decoding only helps when the source opened but nothing played. */
    fun onError(remote: Boolean, hardware: Boolean): StopAction = when {
        (!remote || (opened && !advanced)) && recoverDecoder(hardware) -> StopAction.SOFTWARE_DECODER
        remote -> StopAction.RECONNECT
        else -> StopAction.GIVE_UP
    }

    fun recoverDecoder(enabled: Boolean): Boolean {
        if (!enabled || software) return false
        software = true
        return true
    }

    companion object {
        private const val END_MARGIN_MS = 15_000L
        private const val SAME_PLACE_MS = 5_000L

        fun retryDelayMs(attempt: Int): Long = (1200L * attempt).coerceAtMost(6000L)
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
