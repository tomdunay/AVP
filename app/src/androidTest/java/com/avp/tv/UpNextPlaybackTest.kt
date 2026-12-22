package com.avp.tv

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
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
import java.util.concurrent.atomic.AtomicReference

@OptIn(ExperimentalTestApi::class)
class UpNextPlaybackTest {
    @get:Rule val compose = createComposeRule()
    @Test fun automaticAdvance() = exercise("auto")
    @Test fun tapTitle() = exercise("title")
    @Test fun remoteOk() = exercise("remote")
    @Test fun touchPlayNow() = exercise("touch")
    @Test fun remoteDismiss() = exercise("dismiss")

    private fun exercise(action: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Assume.assumeTrue(context.packageName.endsWith(".lab"))
        if (action == "touch") Assume.assumeTrue(context.packageManager.hasSystemFeature("android.hardware.touchscreen"))
        val clips = (1..2).map {
            val file = silentClip(context.cacheDir, "episode$it.wav", 80)
            NetworkFileItem.video(Uri.fromFile(file).toString(), file.name, "", NetworkProtocol.HTTP, 0)
        }
        val ref = AtomicReference<VlcPlayerController>()
        val index = mutableStateOf(0)
        compose.setContent {
            AvpTheme {
                val i = index.value
                PlayerScreen(session = PlaybackSession(clips[i], clips, i, emptyList(), 0, null, ""),
                    settings = AppSettings(), onSaveProgress = { _, _ -> },
                    onPlayNext = { index.value++; true }, onPlayPrevious = { false },
                    onExit = {}, onController = { ref.set(it) })
            }
        }
        compose.waitUntil(10000) { (ref.get()?.currentPositionMs() ?: 0) > 500 }
        val player = ref.get()
        compose.waitUntil(5000) { player.uiState.value.isPlaying && player.currentDurationMs() > 60000 }
        compose.onRoot().performKeyInput { pressKey(Key.Back) }
        compose.runOnUiThread { player.seekTo(55000) }
        compose.waitUntil(5000) { player.currentPositionMs() in 55001..65000 }
        val label = context.getString(R.string.play_now)
        compose.waitUntil(12000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        when (action) {
            "auto" -> compose.runOnUiThread { player.seekTo(78000) }
            "title" -> compose.onNodeWithText(clips[1].name).performTouchInput { click() }
            "touch" -> compose.onNodeWithText(label).performTouchInput { click() }
            "remote" -> compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            else -> {
                compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
                compose.onNodeWithText(context.getString(R.string.action_dismiss)).assertIsFocused()
                compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
                compose.onNodeWithText(label).assertDoesNotExist()
                Assert.assertEquals(0, index.value)
                Assert.assertTrue(player.uiState.value.isPlaying)
                return
            }
        }
        compose.waitUntil(8000) {
            player.uiState.value.activeMediaUri == clips[1].fullUri && player.uiState.value.isPlaying &&
                player.currentPositionMs() in 100..10000
        }
        Assert.assertEquals(1, index.value)
    }
}
