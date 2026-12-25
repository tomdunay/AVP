package com.avp.tv.player

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** One piece of a live channel. */
internal class HlsSegment(val url: String, val number: Long, val keyUrl: String?, val iv: ByteArray?)

internal class HlsPlaylist(val segments: List<HlsSegment>, val pieceMs: Long, val ended: Boolean)

/** Null for anything but plain or AES-128 pieces that can simply be played one after the other. */
internal fun parseHlsPieces(base: String, text: String): HlsPlaylist? {
    if (!text.trimStart().startsWith("#EXTM3U")) return null
    val segments = ArrayList<HlsSegment>()
    var number = 0L
    var pieceMs = 4_000L
    var keyUrl: String? = null
    var iv: ByteArray? = null
    var ended = false
    fun attribute(line: String, name: String) =
        Regex("[:,]$name=(?:\"([^\"]*)\"|([^,]*))").find(line)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
    for (raw in text.lineSequence()) {
        val line = raw.trim()
        when {
            line.isEmpty() -> Unit
            line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> number = line.substringAfter(':').trim().toLongOrNull() ?: 0L
            line.startsWith("#EXT-X-TARGETDURATION:") ->
                pieceMs = ((line.substringAfter(':').trim().toFloatOrNull() ?: 4f) * 1000).toLong().coerceIn(1_000L, 15_000L)
            line.startsWith("#EXT-X-KEY:") -> when (attribute(line, "METHOD")) {
                "NONE" -> { keyUrl = null; iv = null }
                "AES-128" -> {
                    keyUrl = URL(URL(base), attribute(line, "URI") ?: return null).toString()
                    iv = attribute(line, "IV")?.let { hex ->
                        hex.drop(2).padStart(32, '0').chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                    }
                }
                else -> return null
            }
            line.startsWith("#EXT-X-MAP") || line.startsWith("#EXT-X-BYTERANGE") -> return null
            line.startsWith("#EXT-X-ENDLIST") -> ended = true
            line.startsWith("#") -> Unit
            else -> {
                segments += HlsSegment(URL(URL(base), line).toString(), number, keyUrl, iv)
                number++
            }
        }
    }
    return HlsPlaylist(segments, pieceMs, ended).takeIf { segments.isNotEmpty() }
}

/** The smallest picture that still looks fine in the corner. */
internal fun previewVariant(variants: List<BitstreamOption>): BitstreamOption? =
    variants.filter { it.height >= 200 }.minWithOrNull(compareBy({ it.height }, { it.bandwidthBps }))
        ?: variants.filter { it.height > 0 }.maxByOrNull { it.height }
        ?: variants.minByOrNull { it.bandwidthBps }

/**
 * Fetches live channels for the preview. Most of the wait for a picture is asking the channel's server for one list after
 * another, so the first piece of the highlighted channel and of the ones beside it is fetched before it is needed.
 */
internal class PreviewFeed {
    private val threads = ThreadPoolExecutor(0, 8, 10L, TimeUnit.SECONDS, SynchronousQueue()) {
        Thread(it, "avp-preview-feed").apply { isDaemon = true }
    }
    private val feeds = LinkedHashMap<String, Feed>()

    /** Servers that send one endless stream; these often allow a single connection, which the player needs. */
    private val endless: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Synchronized fun get(url: String): Feed? {
        feeds[url]?.takeIf { it.isUsable }?.let { return it }
        feeds.remove(url)?.close()
        if (URI_HOST.find(url)?.value in endless) return null
        val feed = Feed(url)
        // Too much going on already: the player opens the channel by itself.
        if (runCatching { threads.execute(feed::start) }.isFailure) return null
        feeds[url] = feed
        return feed
    }

    /** Fetches the beginning of [url]. What was fetched before stays, as the next step may lead there. */
    @Synchronized fun want(url: String) {
        get(url)
        while (feeds.size > MOST_FEEDS) feeds.remove(feeds.keys.first { it != url })?.close()
    }

    /** Fetches the beginnings of [urls] and drops all others. Accounts may be limited to one channel at a time. */
    @Synchronized fun keep(urls: List<String>) {
        feeds.keys.filter { it !in urls }.forEach { feeds.remove(it)?.close() }
        urls.filterNot(ACCOUNT::containsMatchIn).forEach { get(it) }
    }

    fun clear() = keep(emptyList())

    /** Writes the channel into [out] until that is closed. A feed can be used once. */
    @Synchronized fun pump(feed: Feed, out: OutputStream) {
        feeds.values.remove(feed)
        Thread({ out.use { runCatching { feed.pumpInto(it) } } }, "avp-preview-pump").apply { isDaemon = true }.start()
    }

    enum class State { LOADING, READY, UNSUPPORTED }

    inner class Feed(private val channel: String) {
        private val lock = Object()
        private val createdAt = System.nanoTime()
        private var head = ByteArray(64 * 1024)
        private var size = 0
        private var whole = false
        private var wanted = false
        private var stopped = false
        @Volatile private var closed = false
        private var playlistUrl = channel
        private var first: HlsSegment? = null
        private var playlist: HlsPlaylist? = null
        private var key: Pair<String, ByteArray>? = null
        @Volatile private var connection: HttpURLConnection? = null
        @Volatile var state = State.LOADING
            private set

        val isUsable get() = !closed && (System.nanoTime() - createdAt) < FRESH_NS &&
            !(state == State.UNSUPPORTED && (System.nanoTime() - createdAt) > RETRY_NS)

        fun close() = synchronized(lock) {
            // A feed being played is closed by its player.
            if (!wanted) { closed = true; lock.notifyAll() }
        }

        internal fun start() {
            try {
                load()
            } catch (_: Exception) {
            }
            synchronized(lock) {
                stopped = true
                if (state == State.LOADING) state = State.UNSUPPORTED
                lock.notifyAll()
            }
        }

        private fun load() {
            var text = readText(channel) ?: return
            val variants = parseHlsVariants(playlistUrl, text)
            if (variants.isNotEmpty()) text = readText(previewVariant(variants)!!.url) ?: return
            val pieces = parseHlsPieces(playlistUrl, text) ?: return
            playlist = pieces
            // Three from the end, like any player: the newest piece may not have a successor yet.
            val segment = pieces.segments[(pieces.segments.size - 3).coerceAtLeast(0)]
            first = segment
            open(segment, 0).use { input ->
                val buffer = ByteArray(16 * 1024)
                while (!closed) {
                    val count = input.read(buffer)
                    if (count < 0) { whole = true; break }
                    synchronized(lock) {
                        if (size == 0 && count > 0 && buffer[0] != TS_START) return
                        if (size + count > head.size) head = head.copyOf(maxOf(head.size * 2, size + count))
                        buffer.copyInto(head, size, 0, count)
                        size += count
                        if (size >= ENOUGH_BYTES) state = State.READY
                        lock.notifyAll()
                    }
                    if (synchronized(lock) { size >= (if (wanted) MOST_BYTES else HEAD_BYTES) }) break
                }
                if (whole && size > 0) state = State.READY
                if (!whole) connection?.disconnect()
            }
        }

        /** Waits for the beginning of the channel, as long as [stillNeeded]. */
        fun await(stillNeeded: () -> Boolean): State {
            val until = System.nanoTime() + 6_000_000_000L
            synchronized(lock) {
                if (closed) return State.UNSUPPORTED
                wanted = true
                while (state == State.LOADING && stillNeeded() && System.nanoTime() < until) lock.wait(30)
                if (state != State.READY || !stillNeeded()) wanted = false
                return state
            }
        }

        internal fun pumpInto(out: OutputStream) {
            var sent = 0
            while (true) {
                val end = synchronized(lock) {
                    while (sent == size && !stopped) lock.wait(500)
                    size
                }
                if (end == sent) break
                out.write(head, sent, end - sent)
                sent = end
            }
            val opening = first ?: return
            // The rest of a first piece that was only partly fetched.
            if (!whole) try {
                open(opening, sent).use { it.copyTo(out, 16 * 1024) }
            } catch (gone: PieceMissing) {
                // Fetched a while ago; the channel goes on with a newer piece.
            }
            head = ByteArray(0)
            var next = opening.number + 1
            var quiet = 0
            while (quiet < 12) {
                val list = playlist ?: return
                val piece = list.segments.firstOrNull { it.number >= next }
                if (piece != null) {
                    quiet = 0
                    next = piece.number + 1
                    try {
                        open(piece, 0).use { it.copyTo(out, 16 * 1024) }
                    } catch (failure: PieceMissing) {
                        // One lost piece is a hiccup, not the end.
                    }
                    continue
                }
                if (list.ended) return
                quiet++
                Thread.sleep(list.pieceMs / 3)
                playlist = readText(playlistUrl)?.let { parseHlsPieces(playlistUrl, it) } ?: list
            }
        }

        private fun readText(url: String): String? {
            val connection = connect(url, 0)
            val bytes = connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    // A raw stream has no end; a playlist says at once that it is one.
                    if (out.size() == 0 && count > 0 && buffer[0] == TS_START) {
                        connection.disconnect()
                        URI_HOST.find(channel)?.let { endless += it.value }
                        return null
                    }
                    out.write(buffer, 0, count)
                    if (out.size() > LONGEST_LIST) { connection.disconnect(); return null }
                }
                out.toByteArray()
            }
            playlistUrl = connection.url.toString()
            return String(bytes, Charsets.UTF_8)
        }

        /** The piece from byte [from] on, decrypted. */
        private fun open(piece: HlsSegment, from: Int): InputStream {
            val keyUrl = piece.keyUrl
            if (keyUrl == null) {
                val connection = connect(piece.url, from)
                val input = connection.inputStream
                if (from > 0 && connection.responseCode != 206) skip(input, from)
                return input
            }
            val secret = key?.takeIf { it.first == keyUrl }?.second
                ?: connect(keyUrl, 0).inputStream.use { it.readBytes() }.also { key = keyUrl to it }
            val iv = piece.iv ?: ByteArray(16).also { for (i in 0 until 8) it[15 - i] = (piece.number shr (8 * i)).toByte() }
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(secret, "AES"), IvParameterSpec(iv))
            return CipherInputStream(connect(piece.url, 0).inputStream, cipher).also { if (from > 0) skip(it, from) }
        }

        private fun skip(input: InputStream, count: Int) {
            val buffer = ByteArray(16 * 1024)
            var left = count
            while (left > 0) left -= input.read(buffer, 0, minOf(left, buffer.size)).also { if (it < 0) return }
        }

        private fun connect(address: String, from: Int): HttpURLConnection {
            var url = URL(address)
            repeat(6) {
                if (closed) throw IOException("closed")
                val next = url.openConnection() as HttpURLConnection
                next.connectTimeout = 5_000
                next.readTimeout = 6_000
                // Java does not follow a redirect from http to https by itself.
                next.instanceFollowRedirects = false
                next.setRequestProperty("User-Agent", "VLC/3.0.21 LibVLC/3.0.21")
                if (from > 0) next.setRequestProperty("Range", "bytes=$from-")
                connection = next
                val code = next.responseCode
                if (code in 300..399) {
                    url = URL(url, next.getHeaderField("Location") ?: throw IOException("redirect"))
                    // Read to the end, so that the connection can be used again.
                    runCatching { next.inputStream.use { it.readBytes() } }
                    return@repeat
                }
                if (code !in 200..299) throw PieceMissing(code)
                return next
            }
            throw IOException("too many redirects")
        }
    }

    private class PieceMissing(code: Int) : IOException("HTTP $code")

    private companion object {
        const val TS_START = 0x47.toByte()

        /** Enough to tell the format and start decoding. */
        const val ENOUGH_BYTES = 24 * 1024

        /** Holds the first picture even of a channel that only comes in high quality. */
        const val HEAD_BYTES = 512 * 1024
        const val MOST_BYTES = 4 * 1024 * 1024
        val URI_HOST = Regex("^[a-zA-Z]+://[^/]+")
        val ACCOUNT = Regex("/live/[^/]+/[^/]+/\\d+|[?&]password=")
        const val LONGEST_LIST = 1024 * 1024
        const val FRESH_NS = 90_000_000_000L
        const val MOST_FEEDS = 6
        const val RETRY_NS = 5_000_000_000L
    }
}
