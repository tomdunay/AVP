package com.avp.tv

import android.net.Uri
import android.os.*
import androidx.compose.runtime.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.avp.tv.data.model.*
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.player.*
import com.avp.tv.ui.PlaybackSession
import com.avp.tv.ui.theme.AvpTheme
import org.junit.*
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class PlaybackBench {
    @get:Rule val compose = createComposeRule()
    @Test fun exercise() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        Assume.assumeTrue(context.packageName.endsWith(".lab"))
        fun report(message: String) {
            instrumentation.sendStatus(2, Bundle().apply { putString("stream", "AVPMETRIC $message\n") })
        }
        val args = InstrumentationRegistry.getArguments()
        val network = args.getString("clip")
        val uhd = args.getString("uhd") == "true"
        val clips = if (network != null) listOf(NetworkFileItem.video(network, "Stream", "", NetworkProtocol.HTTP))
            else (if (uhd) listOf("uhd") else listOf("24","30","60")).map { fps ->
                val file = File(context.cacheDir, "$fps.mp4")
                instrumentation.context.assets.open(file.name).use { src -> file.outputStream().use { src.copyTo(it) } }
                NetworkFileItem.video(Uri.fromFile(file).toString(), file.name, "", NetworkProtocol.HTTP, 0)
            }
        val active = mutableStateOf(-1)
        val ref = AtomicReference<VlcPlayerController>()
        val modes = listOf(HwDecodingMode.AUTO,HwDecodingMode.DECODING_ONLY,HwDecodingMode.FULL)
        compose.setContent {
            val i = active.value
            if (i >= 0) AvpTheme {
                val file = clips[i%clips.size]
                PlayerScreen(session = PlaybackSession(file,listOf(file),0,emptyList(),0,null,"", isIptv = network != null),
                    settings = AppSettings(hwDecodingMode = modes[i/3%3]), onSaveProgress = {_,_->},
                    onPlayNext = {false}, onPlayPrevious = {false}, onExit = {}, onController = { ref.set(it) })
            }
        }
        fun now() = SystemClock.elapsedRealtime()
        fun until(timeout: Long, test: () -> Boolean): Boolean {
            val end = now()+timeout
            while (now()<end) { if(test()) return true; compose.mainClock.advanceTimeBy(48); Thread.sleep(48) }
            return false
        }
        var failures = 0
        val cycles = InstrumentationRegistry.getArguments().getString("cycles")?.toInt() ?: 20
        require(cycles in 1..200)
        repeat(cycles) { i ->
            val start = now()
            compose.runOnUiThread { active.value = i }
            compose.waitUntil(10000) { ref.get()!=null }
            val player = ref.get()
            val advanced = until(if (network != null) 30000 else 10000) { player.currentPositionMs()>100 }
            val first = now()-start
            var pixels = AtomicBoolean()
            if (advanced) compose.runOnUiThread {
                player.captureAnalysisBitmap { bmp ->
                    if (bmp!=null) { pixels.set((10..150 step 10).any { (bmp.getPixel(it,45) and 0xffffff)>0 }); bmp.recycle() }
                }
            }
            var seek = true
            var paused = true
            if (advanced && network != null) {
                val seconds = args.getString("seconds")?.toInt() ?: 60
                var bufferingSamples = 0
                var stalledSamples = 0
                var previous = player.currentPositionMs()
                repeat(seconds) {
                    compose.mainClock.advanceTimeBy(1000)
                    Thread.sleep(1000)
                    val current = player.currentPositionMs()
                    if (player.uiState.value.isBuffering) bufferingSamples++
                    if (current == previous) stalledSamples++
                    previous = current
                    if (it % 15 == 0) {
                        report("second=$it position=" + player.currentPositionMs() + " pssKb=" + Debug.getPss())
                        player.samplePlayback { m -> report("displayed=" + m.displayed + " dropped=" + m.dropped + " mbps=" + m.bitrateMbps) }
                    }
                }
                report("seconds=$seconds bufferingSamples=$bufferingSamples stalledSamples=$stalledSamples")
                seek = stalledSamples <= seconds / 10 && bufferingSamples <= seconds / 10
            } else if (advanced && i < 9) {
                Thread.sleep(1800)
                compose.runOnUiThread { player.pause() }
                paused = until(1500) { !player.uiState.value.isPlaying }
                compose.runOnUiThread { player.seekTo(6000L); player.play() }
                seek = until(if (uhd) 9000 else 4000) { player.currentPositionMs()>6500L }
            } else Thread.sleep(350)
            if (uhd) player.samplePlayback { m -> report("displayed=" + m.displayed + " dropped=" + m.dropped) }
            if (uhd) Thread.sleep(250)
            val state = player.uiState.value
            if (!advanced || !pixels.get() || !paused || !seek || state.errorMessage != null) failures++
            report("i=$i fps=" + state.videoFps + " mode=" + modes[i/3%3] + " ms=$first advanced=$advanced pixels=$pixels paused=$paused seek=$seek end=" + player.currentPositionMs() + " error=" + (state.errorMessage!=null))
            compose.runOnUiThread { active.value = -1 }
            compose.mainClock.advanceTimeBy(100)
            ref.set(null)
            Thread.sleep(400)
            if (i == 0 || i % 10 == 9 || i == cycles - 1) {
                Thread.sleep(800)
                report("cycle=$i pssKb=" + Debug.getPss() + " nativeKb=" + Debug.getNativeHeapAllocatedSize()/1024)
            }
        }
        Thread.sleep(10000)
        report("idle pssKb=" + Debug.getPss() + " nativeKb=" + Debug.getNativeHeapAllocatedSize()/1024)
        Assert.assertEquals("failed playback cycles", 0, failures)
    }
}
