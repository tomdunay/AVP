package com.avp.tv

import com.avp.tv.player.BitstreamOption
import com.avp.tv.player.PreviewFeed
import com.avp.tv.player.parseHlsPieces
import com.avp.tv.player.previewVariant
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

class PreviewFeedTest {
    /** Serves [files] until closed; "null" is not found. */
    private class Server(val files: (String) -> ByteArray?) : AutoCloseable {
        private val socket = ServerSocket(0)
        val base = "http://127.0.0.1:${socket.localPort}"
        init {
            thread(isDaemon = true) {
                while (true) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: return@thread
                    thread(isDaemon = true) {
                        runCatching {
                            client.use {
                                val lines = generateSequence(it.getInputStream().bufferedReader()::readLine).takeWhile(String::isNotEmpty).toList()
                                val from = lines.firstOrNull { l -> l.startsWith("Range:") }?.substringAfter("bytes=")?.trimEnd('-')?.toInt() ?: 0
                                val body = files(lines[0].split(' ')[1])
                                val out = it.getOutputStream()
                                if (body == null) out.write("HTTP/1.1 404 No\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                                else {
                                    out.write("HTTP/1.1 ${if (from > 0) 206 else 200} OK\r\nContent-Length: ${body.size - from}\r\nConnection: close\r\n\r\n".toByteArray())
                                    out.write(body, from, body.size - from)
                                }
                                out.flush()
                            }
                        }
                    }
                }
            }
        }
        override fun close() = socket.close()
    }

    private fun piece(seed: Int, size: Int) = ByteArray(size) { (it * 31 + seed).toByte() }.also { it[0] = 0x47 }

    private fun play(server: Server, path: String): ByteArray {
        val feeds = PreviewFeed()
        val feed = feeds.get(server.base + path)!!
        assertEquals(PreviewFeed.State.READY, feed.await { true })
        val done = CountDownLatch(1)
        val out = object : ByteArrayOutputStream() { override fun close() = done.countDown() }
        feeds.pump(feed, out)
        assertEquals(true, done.await(10, TimeUnit.SECONDS))
        return out.toByteArray()
    }

    @Test fun piecesArriveWholeAndInOrder() {
        // The first is larger than what is fetched ahead, so its rest is asked for separately.
        val pieces = listOf(piece(1, 900_000), piece(2, 5_000), piece(3, 70_000))
        Server { path ->
            when (path) {
                "/tv.m3u8" -> "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=900,RESOLUTION=640x360\nlow/list.m3u8\n".toByteArray()
                "/low/list.m3u8" -> "#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\n0.ts\n#EXTINF:1,\n1.ts\n#EXTINF:1,\n2.ts\n#EXT-X-ENDLIST\n".toByteArray()
                else -> pieces.getOrNull(path.removePrefix("/low/").removeSuffix(".ts").toInt())
            }
        }.use { server -> assertArrayEquals(pieces.reduce(ByteArray::plus), play(server, "/tv.m3u8")) }
    }

    @Test fun lockedPiecesAreOpenedWithTheirOwnNumber() {
        val secret = ByteArray(16) { it.toByte() }
        val plain = listOf(piece(4, 600_001), piece(5, 40_000), piece(6, 1_000))
        fun locked(index: Int): ByteArray = Cipher.getInstance("AES/CBC/PKCS5Padding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(secret, "AES"), IvParameterSpec(ByteArray(16).also { it[15] = (7 + index).toByte() }))
            doFinal(plain[index])
        }
        Server { path ->
            when (path) {
                "/list.m3u8" -> ("#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:7\n#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\n" +
                    "#EXTINF:1,\n0\n#EXTINF:1,\n1\n#EXTINF:1,\n2\n#EXT-X-ENDLIST\n").toByteArray()
                "/key" -> secret
                else -> locked(path.drop(1).toInt())
            }
        }.use { server -> assertArrayEquals(plain.reduce(ByteArray::plus), play(server, "/list.m3u8")) }
    }

    @Test fun missingPieceIsSkippedAndOtherFormatsAreLeftToThePlayer() {
        Server { path ->
            when (path) {
                "/list.m3u8" -> "#EXTM3U\n#EXTINF:1,\n0\n#EXTINF:1,\n1\n#EXTINF:1,\n2\n#EXT-X-ENDLIST\n".toByteArray()
                "/0", "/2" -> piece(path[1].code, 30_000)
                "/raw" -> piece(1, 100_000)
                else -> null
            }
        }.use { server ->
            assertArrayEquals(piece('0'.code, 30_000) + piece('2'.code, 30_000), play(server, "/list.m3u8"))
            for (path in listOf("/raw", "/gone")) assertEquals(PreviewFeed.State.UNSUPPORTED, PreviewFeed().get(server.base + path)!!.await { true })
        }
        assertNull(parseHlsPieces("http://a/b", "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:1,\n0.m4s\n"))
        assertNull(parseHlsPieces("http://a/b", "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"k\"\n#EXTINF:1,\n0.ts\n"))
    }

    @Test fun smallestDecentPictureIsChosen() {
        fun quality(height: Int, rate: Long) = BitstreamOption("u$height", rate, height = height)
        assertEquals(216, previewVariant(listOf(quality(720, 3000), quality(216, 434), quality(144, 200)))!!.height)
        assertEquals(1080, previewVariant(listOf(quality(1080, 5000), quality(0, 64)))!!.height)
    }
}
