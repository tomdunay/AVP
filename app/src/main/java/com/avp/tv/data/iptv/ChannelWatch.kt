package com.avp.tv.data.iptv

import org.json.JSONObject
import kotlin.math.pow

/** How much a channel is watched: minutes that fade with time, as they stood at [atMs]. */
data class ChannelWatch(val minutes: Double, val atMs: Long) {
    fun scoreAt(now: Long) = minutes * 0.5.pow((now - atMs).coerceAtLeast(0L).toDouble() / HALF_LIFE_MS)

    companion object {
        /** Shorter than this is flicking past, not watching. */
        const val MIN_WATCH_MS = 30_000L

        /** Two weeks without watching halves a channel's score. */
        private const val HALF_LIFE_MS = 14 * 86_400_000L

        /** A TV left on overnight should not outweigh weeks of real use. */
        private const val MAX_MINUTES_PER_VIEWING = 180.0
        private const val MAX_CHANNELS = 300

        fun record(watches: Map<String, ChannelWatch>, url: String, watchedMs: Long, now: Long): Map<String, ChannelWatch> {
            if (watchedMs < MIN_WATCH_MS) return watches
            val added = (watchedMs / 60_000.0).coerceAtMost(MAX_MINUTES_PER_VIEWING)
            val all = watches + (url to ChannelWatch((watches[url]?.scoreAt(now) ?: 0.0) + added, now))
            return if (all.size <= MAX_CHANNELS) all
                else all.entries.sortedByDescending { it.value.scoreAt(now) }.take(MAX_CHANNELS).associate { it.key to it.value }
        }

        /** Place of each watched channel, the most watched being 0. */
        fun ranks(watches: Map<String, ChannelWatch>, now: Long): Map<String, Int> =
            watches.entries.sortedByDescending { it.value.scoreAt(now) }.withIndex().associate { (place, entry) -> entry.key to place }

        fun encode(watches: Map<String, ChannelWatch>): String = JSONObject().apply {
            watches.forEach { (url, watch) -> put(url, "${watch.minutes} ${watch.atMs}") }
        }.toString()

        fun decode(text: String?): Map<String, ChannelWatch> = runCatching {
            val json = JSONObject(text ?: return emptyMap())
            json.keys().asSequence().associateWith { url ->
                val (minutes, at) = json.getString(url).split(' ')
                ChannelWatch(minutes.toDouble(), at.toLong())
            }
        }.getOrDefault(emptyMap())
    }
}
