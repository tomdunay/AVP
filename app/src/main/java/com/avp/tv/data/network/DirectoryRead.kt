package com.avp.tv.data.network

import com.avp.tv.data.cache.DirectoryLruCache
import com.avp.tv.data.model.NetworkFileItem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.IOException

// Some NAS devices finish a listing with zero entries while the disk is waking.
// The first such listing goes to onUnconfirmed so the screen need not wait for the retries,
// unless a cached listing is already showing.
// Retry the raw listing, never a filtered/search result. Stop starting new requests
// once the first attempts have already given the drive time to spin up.
internal suspend fun DirectoryLruCache.readDirectory(
    key: String,
    smb: Boolean,
    manualRefresh: Boolean = false,
    onUnconfirmed: suspend (List<NetworkFileItem>) -> Unit = {},
    fetch: suspend (retry: Boolean) -> List<NetworkFileItem>
): List<NetworkFileItem> {
    val previous = get(key)
    val started = System.nanoTime()
    val waits = if (smb || previous != null) longArrayOf(1_000, 3_000, 6_000) else longArrayOf(1_000)
    fun budgetExpired() = System.nanoTime() - started >= 20_000_000_000L
    var attempt = 0
    var hadFailure = false
    var reported = previous != null
    while (true) {
        currentCoroutineContext().ensureActive()
        val items = try {
            fetch(attempt > 0)
        } catch (e: IOException) {
            if (e is NoSharedFoldersException || hadFailure || attempt == waits.size || budgetExpired() ||
                e.message?.contains("auth", ignoreCase = true) == true ||
                e.message?.contains("access denied", ignoreCase = true) == true) throw e
            hadFailure = true
            delay(waits[attempt++])
            continue
        }
        currentCoroutineContext().ensureActive()
        if (items.any { it.isDirectory || it.isVideo }) {
            put(key, items)
            return items
        }
        if (attempt == waits.size || budgetExpired()) {
            // Retain the cached parent after a suspicious empty reply. A second explicit
            // refresh can confirm a real deletion, but only after repeated clean reads.
            if (previous != null) {
                if (manualRefresh && previous.unconfirmedEmpty && !hadFailure && attempt == waits.size) {
                    invalidateIfCurrent(key, previous)
                } else {
                    markEmptyResponse(key, previous)
                    throw IOException("Could not confirm directory contents")
                }
            }
            return items
        }
        if (!reported) {
            reported = true
            onUnconfirmed(items)
        }
        delay(waits[attempt++])
    }
}
