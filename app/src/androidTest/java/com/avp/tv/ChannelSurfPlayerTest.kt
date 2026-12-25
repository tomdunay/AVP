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
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

@OptIn(ExperimentalTestApi::class)
class ChannelSurfPlayerTest {
    @get:Rule val compose = createComposeRule()
    private val index = mutableStateOf(0)
    private val favorite = mutableStateOf(false)
    private val pinned = mutableStateOf(false)
    private val player = AtomicReference<VlcPlayerController>()

    private fun play(live: Boolean) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Assume.assumeTrue(context.packageName.endsWith(".lab"))
        val clips = (1..3).map {
            val file = silentClip(context.cacheDir, "channel$it.wav", 60)
            NetworkFileItem.video(Uri.fromFile(file).toString(), "Channel $it", "", NetworkProtocol.HTTP, 0)
        }
        compose.setContent {
            AvpTheme {
                PlayerScreen(session = PlaybackSession(clips[index.value], clips, index.value, emptyList(), 0, null, "", isIptv = live),
                    settings = AppSettings(), onSaveProgress = { _, _ -> },
                    onPlayNext = { false }, onPlayPrevious = { false }, onExit = {},
                    isFavoriteChannel = favorite.value, isPinnedChannel = pinned.value,
                    onToggleFavoriteChannel = { favorite.value = !favorite.value },
                    onTogglePinChannel = { pinned.value = !pinned.value },
                    onTuneChannel = { index.value = it; true }, onController = { player.set(it) })
            }
        }
        compose.waitUntil(10000) { (player.get()?.currentPositionMs() ?: 0) > 500 }
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun waitForChannel(wanted: Int) = compose.waitUntil(8000) { index.value == wanted }

    @Test fun remoteChangesLiveChannels() {
        play(live = true)
        press(Key.DirectionRight)
        waitForChannel(1)
        press(Key.DirectionRight)
        waitForChannel(2)
        press(Key.ChannelUp)
        waitForChannel(0)
        press(Key.ChannelDown)
        waitForChannel(2)
        press(Key.Two)
        press(Key.DirectionCenter)
        waitForChannel(1)
        compose.waitUntil(8000) { player.get().uiState.value.isPlaying }
    }

    @Test fun favoriteAndPinAreInTheChannelControls() {
        play(live = true)
        press(Key.DirectionCenter)
        compose.onNodeWithText("Favorite").performClick()
        compose.waitUntil(3000) { favorite.value }
        compose.onNodeWithText("Pin", substring = true).assertDoesNotExist()
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Keep at top of list").performScrollTo().performClick()
        compose.waitUntil(3000) { pinned.value }
        compose.onNodeWithText("Keep at top of list").performClick()
        compose.waitUntil(3000) { !pinned.value }
        assertEquals(0, index.value)
    }

    @Test fun arrowsStillSeekInVideos() {
        play(live = false)
        compose.onNodeWithText("Favorite").assertDoesNotExist()
        press(Key.Back)
        val before = player.get().currentPositionMs()
        press(Key.DirectionRight)
        compose.waitUntil(8000) { player.get().currentPositionMs() > before + 5000 }
        press(Key.ChannelUp)
        press(Key.Two)
        compose.mainClock.advanceTimeBy(3000)
        assertEquals(0, index.value)
    }
}
