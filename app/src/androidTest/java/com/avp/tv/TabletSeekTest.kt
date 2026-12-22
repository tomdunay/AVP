package com.avp.tv

import android.net.Uri
import androidx.compose.ui.geometry.Offset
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

class TabletSeekTest {
    @get:Rule val compose = createComposeRule()

    @Test fun doubleTapSeeksBothWays() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Assume.assumeTrue(context.packageName.endsWith(".lab"))
        Assume.assumeTrue(context.resources.configuration.smallestScreenWidthDp >= 600 &&
            context.packageManager.hasSystemFeature("android.hardware.touchscreen") &&
            !context.packageManager.hasSystemFeature("android.software.leanback"))
        val file = silentClip(context.cacheDir, "seek.wav", 40)
        val item = NetworkFileItem.video(Uri.fromFile(file).toString(), file.name, "", NetworkProtocol.HTTP, 0)
        val ref = AtomicReference<VlcPlayerController>()
        compose.setContent {
            AvpTheme {
                PlayerScreen(session = PlaybackSession(item, listOf(item), 0, emptyList(), 0, null, ""),
                    settings = AppSettings(), onSaveProgress = { _, _ -> }, onPlayNext = { false },
                    onPlayPrevious = { false }, onExit = {}, onController = { ref.set(it) })
            }
        }
        compose.waitUntil(10000) { (ref.get()?.currentPositionMs() ?: 0) > 500 }
        val player = ref.get()
        fun checkSeek(fraction: Float, delta: Long) {
            val target = player.currentPositionMs() + delta
            compose.onRoot().performTouchInput { doubleClick(Offset(width * fraction, height * 0.45f)) }
            compose.waitUntil(3000) { abs(player.currentPositionMs() - target) < 1500 }
        }
        checkSeek(0.75f, 10000)
        checkSeek(0.25f, -10000)
        for (playing in listOf(false, true)) {
            compose.onRoot().performTouchInput { doubleClick(Offset(center.x, height * 0.45f)) }
            compose.waitUntil(3000) { player.uiState.value.isPlaying == playing }
        }
    }
}

internal fun silentClip(directory: File, name: String, seconds: Int): File {
    val file = File(directory, name)
    val pcm = ByteArray(seconds * 8000 * 2)
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVEfmt ".toByteArray())
        .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000)
        .putShort(2).putShort(16).put("data".toByteArray()).putInt(pcm.size)
    file.writeBytes(header.array() + pcm)
    return file
}
