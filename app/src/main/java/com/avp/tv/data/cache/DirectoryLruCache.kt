package com.avp.tv.data.cache

import com.avp.tv.data.model.NetworkFileItem

/**
 * Thread-safe in-memory LRU cache for network directory listings.
 * Enables <16ms instant back-navigation and repeat folder access.
 */
class DirectoryLruCache(private val maxEntries: Int = 64) {

    data class CachedDirectory(
        val items: List<NetworkFileItem>,
        val subtitles: List<NetworkFileItem> = items.filter { it.isSubtitle },
        val timestampMs: Long = System.currentTimeMillis(),
        val unconfirmedEmpty: Boolean = false
    )

    private val map = object : LinkedHashMap<String, CachedDirectory>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedDirectory>?): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun get(key: String): CachedDirectory? = map[key]

    @Synchronized
    fun put(key: String, items: List<NetworkFileItem>) {
        map[key] = CachedDirectory(
            items = items,
            subtitles = items.filter { it.isSubtitle },
            timestampMs = System.currentTimeMillis()
        )
    }

    // Compare by identity so a slow response cannot expire a newer listing.
    @Synchronized
    internal fun markEmptyResponse(key: String, previous: CachedDirectory) {
        if (map[key] === previous) map[key] = previous.copy(timestampMs = 0L, unconfirmedEmpty = true)
    }

    @Synchronized
    internal fun invalidateIfCurrent(key: String, previous: CachedDirectory) {
        if (map[key] === previous) map.remove(key)
    }

    @Synchronized
    fun invalidate(key: String) {
        map.remove(key)
    }

    @Synchronized
    fun invalidateWhere(predicate: (String) -> Boolean) {
        val it = map.keys.iterator()
        while (it.hasNext()) {
            if (predicate(it.next())) it.remove()
        }
    }

    @Synchronized
    fun clear() {
        map.clear()
    }

    @Synchronized
    fun size(): Int = map.size
}
