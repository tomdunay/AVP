package com.avp.tv.player

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.net.toUri
import com.avp.tv.data.model.HwDecodingMode
import com.avp.tv.data.prefs.AppSettings
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Shows a live channel small and without sound. Opening and closing run in the background, and
 * apart from each other: a stream that is slow to close must not hold up the next one. Views are
 * only touched on the main thread. Never records what was shown.
 */
internal class PreviewPlayer(context: Context, private val settings: AppSettings) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "avp-preview").apply { isDaemon = true } }
    private val closer = ThreadPoolExecutor(3, 3, 10L, TimeUnit.SECONDS, LinkedBlockingQueue()) {
        Thread(it, "avp-preview-close").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }
    private val device = DevicePlaybackProfile(
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O, Build.MANUFACTURER.equals("Amazon", ignoreCase = true), Build.VERSION.SDK_INT)

    // Worker thread only.
    private var vlc: LibVLC? = null

    /** Changed on the main thread only. */
    @Volatile private var request = 0

    // Main thread only.
    private var player: MediaPlayer? = null
    private var released = false

    /** Gets the engine ready ahead of the first [play]. */
    fun prepare() { if (!released) worker.execute { engine() } }

    private fun engine(): LibVLC? = vlc ?: runCatching {
        LibVLC(app, arrayListOf("--no-audio", "--no-spu", "--http-reconnect", "--ipv4-timeout=5000"))
            .also(VlcDialogs::attach)
    }.getOrNull()?.also { vlc = it }

    fun play(layout: VLCVideoLayout, url: String, onPicture: () -> Unit) {
        if (released) return
        stop()
        val mine = ++request
        worker.execute {
            if (mine != request) return@execute
            val engine = engine() ?: return@execute
            val fresh = MediaPlayer(engine)
            main.post {
                if (released || mine != request) return@post dispose(fresh)
                player = fresh
                var hasOutput = false
                fresh.setEventListener { event ->
                    // The video output exists a moment before its first picture does.
                    if (event.type == MediaPlayer.Event.Vout) hasOutput = event.voutCount > 0
                    if (event.type == MediaPlayer.Event.TimeChanged && hasOutput) main.post { if (mine == request) onPicture() }
                }
                fresh.attachViews(layout, null, false, true)
                fresh.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                worker.execute { if (mine == request) runCatching { open(engine, fresh, url) } }
            }
        }
    }

    private fun open(engine: LibVLC, player: MediaPlayer, url: String) {
        val media = Media(engine, url.toUri())
        val mode = settings.hwDecodingMode
        media.setHWDecoderEnabled(mode != HwDecodingMode.DISABLED, false)
        if (device.disableDirectRendering(mode)) media.addOption(":no-mediacodec-dr")
        media.addOption(":no-audio")
        media.addOption(":network-caching=1000")
        media.addOption(":live-caching=1000")
        // The smallest picture the channel offers is enough at this size.
        media.addOption(":adaptive-logic=highest")
        media.addOption(":adaptive-maxheight=360")
        player.media = media
        media.release()
        player.play()
    }

    fun stop() {
        request++
        val old = player ?: return
        player = null
        old.setEventListener(null)
        runCatching { old.detachViews() }
        dispose(old)
    }

    private fun dispose(old: MediaPlayer) = closer.execute {
        runCatching { old.stop() }
        runCatching { old.release() }
    }

    fun release() {
        if (released) return
        stop()
        released = true
        // Players still closing keep the engine alive until they are done.
        worker.execute { runCatching { vlc?.release() }; vlc = null }
        worker.shutdown()
    }
}
