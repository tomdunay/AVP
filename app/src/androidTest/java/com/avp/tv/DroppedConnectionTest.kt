package com.avp.tv

import android.os.Bundle
import android.os.SystemClock
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.player.PlayerScreen
import com.avp.tv.player.VlcPlayerController
import com.avp.tv.ui.PlaybackSession
import com.avp.tv.ui.theme.AvpTheme
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class DroppedConnectionTest {
    @get:Rule val compose = createComposeRule()
    private val player = AtomicReference<VlcPlayerController>()
    private val saves = Collections.synchronizedList(ArrayList<Pair<Long, Long>>())
    private val nexts = AtomicInteger()
    private var server: SlowServer? = null

    @After fun stop() { server?.close() }

    /** Serves a file at about twice playback speed, and can go away and come back. */
    private class SlowServer(private val file: File) {
        private val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        private val open = Collections.synchronizedList(ArrayList<Socket>())
        @Volatile var down = false
        val requests = AtomicInteger()
        val url = "http://127.0.0.1:${socket.localPort}/movie.wav"

        init { thread(isDaemon = true) { runCatching { while (true) { val s = socket.accept(); thread(isDaemon = true) { runCatching { serve(s) }; runCatching { s.close() } } } } } }

        fun drop() {
            down = true
            synchronized(open) { open.forEach { runCatching { it.close() } }; open.clear() }
        }

        private fun serve(s: Socket) {
            if (down) return
            open.add(s)
            val head = generateSequence { s.getInputStream().bufferedReader(Charsets.ISO_8859_1).let { r ->
                buildString { while (true) { val l = r.readLine() ?: break; if (l.isEmpty()) break; appendLine(l) } } } }.first()
            requests.incrementAndGet()
            val from = Regex("(?i)range: bytes=(\\d+)-").find(head)?.groupValues?.get(1)?.toLong() ?: 0L
            val size = file.length()
            val out = s.getOutputStream()
            out.write(("HTTP/1.1 206 Partial Content\r\nContent-Type: audio/wav\r\nAccept-Ranges: bytes\r\n" +
                "Content-Length: ${size - from}\r\nContent-Range: bytes $from-${size - 1}/$size\r\nConnection: close\r\n\r\n").toByteArray())
            RandomAccessFile(file, "r").use { input ->
                input.seek(from)
                val buffer = ByteArray(3200)
                while (!down) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    Thread.sleep(100)
                }
            }
        }

        fun close() { drop(); runCatching { socket.close() } }
    }

    private fun play(seconds: Int = 120): SlowServer {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Assume.assumeTrue(context.packageName.endsWith(".lab"))
        val source = SlowServer(silentClip(context.cacheDir, "dropped$seconds.wav", seconds)).also { server = it }
        val item = NetworkFileItem.video(source.url, "movie.wav", "", NetworkProtocol.HTTP, 0)
        // Without a saved server, AVP treats an http address as live TV.
        val nas = NetworkServer(1, "Test", NetworkProtocol.HTTP, "127.0.0.1", 80)
        val session = PlaybackSession(item, listOf(item), 0, emptyList(), 0, nas, "")
        compose.setContent {
            AvpTheme {
                PlayerScreen(session = session, settings = AppSettings(),
                    onSaveProgress = { p, d -> saves.add(p to d) },
                    onPlayNext = { nexts.incrementAndGet(); true }, onPlayPrevious = { false },
                    onExit = {}, onController = { player.set(it) })
            }
        }
        compose.waitUntil(15000) { (player.get()?.currentPositionMs() ?: 0) > 6000 }
        return source
    }

    private fun assertNotFinished() {
        assertFalse(player.get().uiState.value.hasEnded)
        assertEquals(0, nexts.get())
        assertTrue("saved as watched: $saves", saves.none { (p, d) -> d > 0 && p >= d * 0.9 })
    }

    @Test fun movieContinuesWhereTheConnectionDropped() {
        val source = play()
        source.drop()
        compose.waitUntil(40000) { player.get().uiState.value.isReconnecting }
        val stoppedAt = player.get().currentPositionMs()
        assertNotFinished()
        SystemClock.sleep(4000)
        source.down = false
        val back = SystemClock.elapsedRealtime()
        compose.waitUntil(20000) { player.get().uiState.value.isPlaying && player.get().currentPositionMs() > stoppedAt + 1500 }
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
            putString("stream", "AVPDROP stoppedAt=$stoppedAt resumedMs=${SystemClock.elapsedRealtime() - back}\n")
        })
        assertTrue(player.get().currentPositionMs() < stoppedAt + 15000)
        assertNotFinished()
    }

    @Test fun retryAfterCancellingKeepsThePlace() {
        val source = play()
        source.drop()
        compose.waitUntil(40000) { player.get().uiState.value.isReconnecting }
        val stoppedAt = player.get().currentPositionMs()
        compose.runOnUiThread { player.get().cancelReconnect() }
        assertNotNull(player.get().uiState.value.errorMessage)
        source.down = false
        compose.runOnUiThread { player.get().retryPlayback() }
        compose.waitUntil(20000) { player.get().uiState.value.isPlaying && player.get().currentPositionMs() > stoppedAt }
        assertNotFinished()
    }

    @Test fun normalEndStillMovesToTheNextVideo() {
        play(seconds = 30)
        compose.waitUntil(40000) { nexts.get() > 0 }
        assertEquals(1, nexts.get())
        assertTrue(player.get().uiState.value.hasEnded)
        assertEquals(1, server!!.requests.get())
    }
}
