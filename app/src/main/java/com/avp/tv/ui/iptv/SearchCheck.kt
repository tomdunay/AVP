package com.avp.tv.ui.iptv

import com.avp.tv.data.iptv.IptvChannel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** [working] keeps the order of the search, best match first. */
data class SearchCheckState(
    val working: List<IptvChannel> = emptyList(),
    val offline: Int = 0,
    val checked: Int = 0,
    val total: Int = 0,
    val done: Boolean = true
)

/** Tries the channels a search found, so that only working ones are shown. */
internal class SearchCheck(
    private val now: () -> Long = System::currentTimeMillis,
    private val probe: suspend (String) -> Boolean
) {
    private class Verdict(val alive: Boolean, val atMs: Long)
    /** Shared by all runs: answers for an earlier search can still be on their way. */
    private val connections = Semaphore(PARALLEL_CHECKS)
    private val verdicts = ConcurrentHashMap<String, Verdict>()

    /** Null when the channel has not been tried lately. */
    private fun known(url: String): Boolean? = verdicts[url]
        ?.takeIf { now() - it.atMs in 0 until if (it.alive) ALIVE_TTL_MS else OFFLINE_TTL_MS }?.alive

    suspend fun run(found: List<IptvChannel>, pauseMs: Long = 0L, publish: (SearchCheckState) -> Unit) = coroutineScope {
        val channels = found.take(MAX_CHECKED)
        fun snapshot(done: Boolean): SearchCheckState {
            val results = channels.map { it to known(it.streamUrl) }
            return SearchCheckState(
                results.filter { it.second == true }.map { it.first },
                results.count { it.second == false }, results.count { it.second != null }, channels.size, done
            )
        }
        val first = snapshot(false)
        if (first.checked == channels.size || first.working.size >= ENOUGH) return@coroutineScope publish(first.copy(done = true))
        publish(first)
        delay(pauseMs)
        val next = AtomicInteger(0)
        val working = AtomicInteger(first.working.size)
        val workers = List(minOf(PARALLEL_CHECKS, channels.size)) {
            launch {
                while (working.get() < ENOUGH) {
                    val url = channels.getOrNull(next.getAndIncrement())?.streamUrl ?: break
                    if (known(url) != null) continue
                    // More typing must not throw away an answer that is already on its way.
                    val alive = connections.withPermit {
                        // An earlier run may have found out in the meantime.
                        known(url) ?: withContext(NonCancellable) {
                            probe(url).also { verdicts[url] = Verdict(it, now()) }
                        }
                    }
                    if (alive) working.incrementAndGet()
                }
            }
        }
        val updates = launch {
            while (true) {
                delay(250)
                publish(snapshot(false))
            }
        }
        workers.joinAll()
        updates.cancel()
        publish(snapshot(true))
    }

    companion object {
        /** The same number as "Check which channels work". */
        private const val PARALLEL_CHECKS = 30
        private const val MAX_CHECKED = 400
        const val ENOUGH = 100
        private const val ALIVE_TTL_MS = 30 * 60_000L

        /** Short, so a hiccup in the network does not hide channels for long. */
        private const val OFFLINE_TTL_MS = 2 * 60_000L
    }
}
