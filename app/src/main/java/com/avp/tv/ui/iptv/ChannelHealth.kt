package com.avp.tv.ui.iptv

import android.os.SystemClock
import com.avp.tv.R
import com.avp.tv.data.iptv.IptvRepository
import com.avp.tv.i18n.str
import com.avp.tv.ui.IptvUiState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal class ChannelHealth(
    private val viewModelScope: CoroutineScope,
    private val iptvRepo: IptvRepository,
    private val _iptvState: MutableStateFlow<IptvUiState>,
    private val directory: ChannelDirectory,
    private val showToast: (String) -> Unit
) {
    private val deadChannelTimestamps = HashMap<String, Long>()
    private var streamCheckJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val persistedDead = iptvRepo.loadPersistedDeadChannels()
            if (persistedDead.isNotEmpty()) {
                synchronized(deadChannelTimestamps) {
                    deadChannelTimestamps.putAll(persistedDead)
                }
                _iptvState.update { it.copy(deadChannelUrls = persistedDead.keys) }
            }
        }
    }

    fun cancelStreamCheck() {
        streamCheckJob?.cancel()
        streamCheckJob = null
        if (_iptvState.value.isCheckingStreams) {
            _iptvState.update {
                it.copy(
                    isCheckingStreams = false,
                    streamCheckCheckedCount = 0,
                    streamCheckTotalCount = 0
                )
            }
        }
    }

    fun checkActiveCountryStreams(hidden: Set<String>) {
        if (_iptvState.value.isCheckingStreams) {
            cancelStreamCheck()
            showToast(str(R.string.stream_check_cancelled))
            return
        }
        val group = _iptvState.value.activeCountryGroup ?: return
        val targets = group.channels.filter { it.streamUrl !in hidden }
        if (targets.isEmpty()) {
            showToast(str(R.string.no_visible_channels))
            return
        }

        streamCheckJob?.cancel()
        streamCheckJob = viewModelScope.launch {
            val total = targets.size
            val checkedCounter = AtomicInteger(0)
            val aliveUrls = Collections.synchronizedSet(HashSet<String>())
            val deadUrls = Collections.synchronizedSet(HashSet<String>())
            val next = AtomicInteger(0)

            _iptvState.update {
                it.copy(
                    isCheckingStreams = true,
                    streamCheckCheckedCount = 0,
                    streamCheckTotalCount = total
                )
            }

            val lastFlushMs = AtomicLong(0L)
            try {
                coroutineScope {
                    // Bound allocations as well as connections for large channel lists.
                    repeat(minOf(10, total)) {
                        launch(Dispatchers.IO) {
                            while (isActive) {
                                val channel = targets.getOrNull(next.getAndIncrement()) ?: break
                                val alive = iptvRepo.probeStreamAlive(channel.streamUrl)
                                if (alive) {
                                    aliveUrls.add(channel.streamUrl)
                                } else {
                                    deadUrls.add(channel.streamUrl)
                                }
                                val done = checkedCounter.incrementAndGet()
                                val nowMs = SystemClock.elapsedRealtime()
                                val prevFlush = lastFlushMs.get()
                                if (done == total || (nowMs - prevFlush >= 450L && lastFlushMs.compareAndSet(prevFlush, nowMs))) {
                                    val deadSnapshot = synchronized(deadUrls) { deadUrls.toSet() }
                                    val aliveSnapshot = synchronized(aliveUrls) { aliveUrls.toSet() }
                                    _iptvState.update { st ->
                                        st.copy(
                                            streamCheckCheckedCount = done,
                                            deadChannelUrls = (st.deadChannelUrls - aliveSnapshot) + deadSnapshot,
                                            aliveChannelUrls = (st.aliveChannelUrls - deadSnapshot) + aliveSnapshot
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val finalDead = synchronized(deadUrls) { deadUrls.toSet() }
                val finalAlive = synchronized(aliveUrls) { aliveUrls.toSet() }
                val now = System.currentTimeMillis()
                val cutoff = now - 24L * 60L * 60L * 1000L
                val persistedSnapshot = synchronized(deadChannelTimestamps) {
                    deadChannelTimestamps.entries.removeAll { it.value < cutoff }
                    finalAlive.forEach { deadChannelTimestamps.remove(it) }
                    finalDead.forEach { deadChannelTimestamps[it] = now }
                    HashMap(deadChannelTimestamps)
                }
                withContext(Dispatchers.IO) {
                    directory.record(finalAlive, finalDead, now)
                    iptvRepo.savePersistedDeadChannels(persistedSnapshot)
                }
                _iptvState.update { st ->
                    st.copy(
                        isCheckingStreams = false,
                        streamCheckCheckedCount = total,
                        streamCheckTotalCount = total,
                        deadChannelUrls = persistedSnapshot.keys,
                        aliveChannelUrls = finalAlive
                    )
                }
                showToast(str(R.string.checked_streams, total, finalAlive.size, finalDead.size))
            } finally {
                if (isActive && _iptvState.value.isCheckingStreams) {
                    _iptvState.update { it.copy(isCheckingStreams = false) }
                }
            }
        }
    }

    fun reportDeadIptvChannel(streamUrl: String) {
        if (streamUrl.isBlank()) return
        val snapshot = synchronized(deadChannelTimestamps) {
            deadChannelTimestamps[streamUrl] = System.currentTimeMillis()
            HashMap(deadChannelTimestamps)
        }
        _iptvState.update { it.copy(deadChannelUrls = snapshot.keys) }
        viewModelScope.launch(Dispatchers.IO) {
            directory.record(emptySet(), setOf(streamUrl), System.currentTimeMillis())
            iptvRepo.savePersistedDeadChannels(snapshot)
        }
    }

}
