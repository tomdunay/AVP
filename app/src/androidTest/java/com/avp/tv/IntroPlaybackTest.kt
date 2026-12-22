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
import com.avp.tv.player.*
import com.avp.tv.ui.PlaybackSession
import com.avp.tv.ui.theme.AvpTheme
import org.junit.*
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference

@OptIn(ExperimentalTestApi::class)
class IntroPlaybackTest {
    @get:Rule val compose = createComposeRule()

    @Test fun savedIntroIsOptionalAndSkipsOnlyOnOk() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Assume.assumeTrue(context.packageName.endsWith(".lab"))
        val file = silentClip(context.cacheDir, "Demo.S01E02.wav", 100)
        val item = NetworkFileItem.video(Uri.fromFile(file).toString(), file.name, "", NetworkProtocol.HTTP, 0)
        val saved = IntroPlayback(context, seasonKey(item.fullUri, "Demo.S01E01.mkv", ""))
        saved.pending = 0L
        saved.markEnd(40000)
        val ref = AtomicReference<VlcPlayerController>()
        val enabled = mutableStateOf(true)
        val label = context.getString(R.string.skip_intro)
        compose.setContent {
            AvpTheme {
                PlayerScreen(session = PlaybackSession(item, listOf(item), 0, emptyList(), 0, null, ""),
                    settings = AppSettings(skipIntro = enabled.value), onSaveProgress = { _, _ -> },
                    onPlayNext = { false }, onPlayPrevious = { false }, onExit = {},
                    onController = { ref.set(it) })
            }
        }
        compose.waitUntil(10000) { (ref.get()?.currentPositionMs() ?: 0L) > 300 }
        compose.waitUntil(8000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        val player = ref.get()
        Assert.assertNull(player.introSessionId)
        compose.runOnIdle { enabled.value = false }
        compose.onNodeWithText(label).assertDoesNotExist()
        compose.runOnIdle { enabled.value = true }
        compose.waitUntil(4000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        Assert.assertTrue(player.currentPositionMs() < 40000)
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5000) { player.currentPositionMs() in 40000..46000 }
        compose.onNodeWithText(label).assertDoesNotExist()
        Assert.assertTrue(player.uiState.value.isPlaying)
        saved.forget()
    }

    @Test fun privateAudioSessionProducesFingerprints() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Assume.assumeTrue(context.packageName.endsWith(".lab") &&
            InstrumentationRegistry.getArguments().getString("testAudio") == "true")
        val file = silentClip(context.cacheDir, "spectrum.wav", 25)
        RandomAccessFile(file, "rw").use { out ->
            out.seek(44)
            val tone = ByteBuffer.allocate(25 * 16000).order(ByteOrder.LITTLE_ENDIAN)
            repeat(25 * 8000) { i ->
                val freq = 320 + (i / 2400 % 10) * 185
                tone.putShort((8000 * kotlin.math.sin(i * freq.toDouble() * Math.PI / 4000)).toInt().toShort())
            }
            out.write(tone.array())
        }
        val item = NetworkFileItem.video(Uri.fromFile(file).toString(), file.name, "", NetworkProtocol.HTTP, 0)
        val ref = AtomicReference<VlcPlayerController>()
        compose.setContent {
            AvpTheme {
                PlayerScreen(session = PlaybackSession(item, listOf(item), 0, emptyList(), 0, null, ""),
                    settings = AppSettings(learnIntros = true), onSaveProgress = { _, _ -> },
                    onPlayNext = { false }, onPlayPrevious = { false }, onExit = {},
                    onController = { ref.set(it) })
            }
        }
        compose.waitUntil(10000) { (ref.get()?.currentPositionMs() ?: 0L) > 300 }
        val player = ref.get()
        val frames = IntArray(14)
        kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeout(12000) {
                sampleSession(requireNotNull(player.introSessionId), player, item.fullUri, frames, null)
            }
        }
        Assert.assertTrue("Expected changing playback spectrum", frames.distinct().size >= 4)
    }
}
