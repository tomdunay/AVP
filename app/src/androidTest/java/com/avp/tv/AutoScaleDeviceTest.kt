package com.avp.tv

import android.graphics.Bitmap
import android.os.Bundle
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.player.*
import com.avp.tv.ui.PlaybackSession
import com.avp.tv.ui.theme.AvpTheme
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import org.junit.*

/** Opt-in live/fixture check. Report the raw surface separately from the final screen. */
class AutoScaleDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun measureFraming() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val url = args.getString("scaleClip")
        Assume.assumeTrue(url != null && inst.targetContext.packageName.endsWith(".lab"))
        val item = NetworkFileItem.video(requireNotNull(url), "Scale test", "", NetworkProtocol.HTTP)
        val player = AtomicReference<VlcPlayerController>()
        compose.setContent {
            AvpTheme {
                PlayerScreen(PlaybackSession(item, listOf(item), 0, emptyList(), 0, null, "", isIptv = true),
                    AppSettings(), onSaveProgress = { _, _ -> }, onPlayNext = { false }, onPlayPrevious = { false },
                    onExit = {}, onController = { player.set(it) })
            }
        }
        compose.waitUntil(30000) { player.get()?.uiState?.value?.isPlaying == true }
        val controller = player.get()
        var visible = false
        var lastShown: FrameBarAnalysis? = null
        repeat(args.getString("samples")?.toInt() ?: 4) { index ->
            repeat(if (index == 0) 32 else 18) {
                compose.mainClock.advanceTimeBy(200)
                Thread.sleep(200)
            }
            val raw = CompletableDeferred<Bitmap?>()
            compose.runOnUiThread { controller.captureAnalysisBitmap { raw.complete(it) } }
            val frame = runBlocking { withTimeout(4000) { raw.await() } }
            val screen = inst.uiAutomation.takeScreenshot()
            val small = Bitmap.createScaledBitmap(screen, 160, 90, true)
            val state = controller.uiState.value
            val size = compose.runOnUiThread { controller.videoSurface()?.let { "${it.width}x${it.height}" } }
            val shown = analyzeFrameBlackBars(small)
            val source = frame?.let { analyzeFrameBlackBars(it) }
            if (source != null && source.verdict != BarVerdict.TOO_DARK && shown.verdict != BarVerdict.TOO_DARK) {
                visible = true
                lastShown = shown
            }
            inst.sendStatus(2, Bundle().apply {
                putString("stream", "surface=$size dar=${state.videoAspectRatio} zoom=${state.autoZoomFactor} raw=$source screen=$shown\n")
            })
            frame?.recycle()
            small.recycle()
            screen.recycle()
        }
        Assert.assertTrue("No decoded picture", visible)
        Assert.assertNotEquals("Four-sided borders remain", BarVerdict.WINDOWBOX_ZOOM, lastShown?.verdict)
        args.getString("expectedZoom")?.toFloat()?.let {
            Assert.assertEquals(it, controller.uiState.value.autoZoomFactor, .035f)
        }
    }
}
