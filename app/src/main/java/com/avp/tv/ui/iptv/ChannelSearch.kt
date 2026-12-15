package com.avp.tv.ui.iptv

import com.avp.tv.data.iptv.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class ChannelSearch(groups: List<IptvCountryGroup>) {
    private class Entry(val channel: IptvChannel, val country: String) {
        val name = channel.name.lowercase()
        val category = channel.category.lowercase()
    }

    private val entries = groups.flatMap { group ->
        val country = IptvSource.displayName(group.country).lowercase()
        group.channels.map { Entry(it, country) }
    }

    suspend fun find(query: String, hidden: Set<String>, favorites: Set<String>): List<IptvChannel> {
        val term = query.trim().lowercase()
        val buckets = List(8) { ArrayList<IptvChannel>() }
        val context = currentCoroutineContext()
        for ((i, entry) in entries.withIndex()) {
            if (i % 256 == 0) context.ensureActive()
            val channel = entry.channel
            if (channel.streamUrl in hidden) continue
            val rank = when {
                entry.name == term -> 0
                entry.name.startsWith(term) -> 2
                term in entry.name -> 4
                term in entry.country || term in entry.category -> 6
                else -> continue
            }
            buckets[if (channel.streamUrl in favorites) rank else rank + 1].add(channel)
        }
        return buckets.flatten()
    }
}
