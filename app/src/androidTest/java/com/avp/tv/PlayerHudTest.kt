package com.avp.tv

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.avp.tv.player.HudFade
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.player.PlayerScreen
import com.avp.tv.player.VlcPlayerController
import com.avp.tv.ui.PlaybackSession
import com.avp.tv.ui.theme.AvpTheme
import org.junit.*
import java.io.File
import java.util.concurrent.atomic.AtomicReference

@OptIn(ExperimentalTestApi::class)
class PlayerHudTest {
    @get:Rule val compose = createComposeRule()

    @Test fun controlsFadeInAndOut() {
        val visible = mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Box(Modifier.size(64.dp).background(Color.Black).testTag("backdrop")) {
                HudFade(visible.value, Modifier) {
                    Box(Modifier.size(64.dp).background(Color.White))
                }
            }
        }
        fun brightnessAfter(ms: Long): Float {
            compose.mainClock.advanceTimeBy(ms)
            return compose.onNodeWithTag("backdrop").captureToImage().toPixelMap()[10, 10].red
        }
        Assert.assertTrue(brightnessAfter(80) in 0.01f..0.99f)
        Assert.assertTrue(brightnessAfter(160) > 0.99f)
        visible.value = false
        Assert.assertTrue(brightnessAfter(130) in 0.01f..0.99f)
        Assert.assertTrue(brightnessAfter(160) < 0.01f)
    }

    @Test fun remoteReachesBothRowsAndTimeline() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        Assume.assumeTrue(context.packageName.endsWith(".lab"))
        val preview = InstrumentationRegistry.getArguments().getString("preview") == "true"
        val file = if (preview) {
            File(context.cacheDir, "24.mp4").also { target ->
                instrumentation.context.assets.open(target.name).use { input ->
                    target.outputStream().use { input.copyTo(it) }
                }
            }
        } else silentClip(context.cacheDir, "hud.wav", 100)
        val item = NetworkFileItem.video(Uri.fromFile(file).toString(), "Across the Divide", "", NetworkProtocol.HTTP, 0)
        val ref = AtomicReference<VlcPlayerController>()
        compose.setContent {
            AvpTheme {
                PlayerScreen(session = PlaybackSession(item, List(8) { item }, 2, emptyList(), 0, null, ""),
                    settings = AppSettings(), onSaveProgress = { _, _ -> }, onPlayNext = { false },
                    onPlayPrevious = { false }, onExit = {}, onController = { ref.set(it) })
            }
        }
        fun press(key: Key) {
            compose.onRoot().performKeyInput { pressKey(key) }
            compose.waitForIdle()
        }
        fun capture(name: String) {
            if (!preview) return
            compose.mainClock.advanceTimeBy(500)
            compose.waitForIdle()
            Thread.sleep(350)
            val bitmap = instrumentation.uiAutomation.takeScreenshot()
            File(context.cacheDir, "$name.png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
        }
        compose.waitUntil(15000) { (ref.get()?.currentPositionMs() ?: 0) > 500 }
        val player = ref.get()
        press(Key.DirectionCenter)
        compose.waitUntil(5000) { !player.uiState.value.isPlaying }
        compose.runOnUiThread { player.seekTo(player.currentDurationMs() / 3) }
        capture("hud")
        press(Key.DirectionDown)
        val play = compose.onNodeWithContentDescription(context.getString(R.string.cd_play_pause))
        play.assertIsFocused()
        press(Key.DirectionRight)
        compose.onNodeWithContentDescription(context.getString(R.string.cd_fast_forward)).assertIsFocused()
        press(Key.DirectionLeft)
        press(Key.DirectionDown)
        capture("tools")
        press(Key.DirectionRight)
        compose.onNode(hasText(context.getString(R.string.more)) and isFocused()).assertIsDisplayed()
        press(Key.DirectionCenter)
        repeat(8) { press(Key.DirectionRight) }
        compose.onNode(hasText(context.getString(R.string.scale_auto), substring = true) and isFocused())
            .assertIsDisplayed()
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        capture("timeline")
        compose.onNodeWithText(context.getString(R.string.hold_to_scrub)).assertIsDisplayed()
    }
}
