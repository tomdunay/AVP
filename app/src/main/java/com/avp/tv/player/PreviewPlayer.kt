package com.avp.tv.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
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
import java.util.concurrent.atomic.AtomicReference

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
    private val fetcher = Executors.newSingleThreadExecutor { Thread(it, "avp-preview-fetch").apply { isDaemon = true } }
    private val device = DevicePlaybackProfile(
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O, Build.MANUFACTURER.equals("Amazon", ignoreCase = true), Build.VERSION.SDK_INT)

    // Worker thread only.
    private var vlc: LibVLC? = null

    private val feed = PreviewFeed()

    /** Changed on the main thread only. */
    @Volatile private var request = 0

    // Main thread only.
    private var player: MediaPlayer? = null
    private var pipe: AtomicReference<ParcelFileDescriptor?>? = null
    private var released = false

    /** Gets the engine ready ahead of the first [play]. */
    fun prepare() { if (!released) worker.execute { engine() } }

    /** Fetches the beginning of the channel that is about to be played. */
    fun fetch(url: String) { if (!released) fetcher.execute { feed.want(url) } }

    /** Fetches the beginnings of the channels that may be next, and drops all others. */
    fun fetchNext(urls: List<String>) { if (!released) fetcher.execute { feed.keep(urls) } }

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
                val source = AtomicReference<ParcelFileDescriptor?>()
                pipe = source
                var hasOutput = false
                fresh.setEventListener { event ->
                    // The video output exists a moment before its first picture does.
                    if (event.type == MediaPlayer.Event.Vout) hasOutput = event.voutCount > 0
                    if (event.type == MediaPlayer.Event.TimeChanged && hasOutput) main.post { if (mine == request) onPicture() }
                }
                fresh.attachViews(layout, null, false, true)
                fresh.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                layout.onFirstPicture { if (mine == request) onPicture() }
                worker.execute { if (mine == request) runCatching { open(engine, fresh, url, source) { mine == request } } }
            }
        }
    }

    private fun open(
        engine: LibVLC, player: MediaPlayer, url: String, source: AtomicReference<ParcelFileDescriptor?>, stillNeeded: () -> Boolean
    ) {
        val fetched = if (url.startsWith("http", ignoreCase = true)) feed.get(url) else null
        val ready = fetched != null && fetched.await(stillNeeded) == PreviewFeed.State.READY
        if (!stillNeeded()) return
        val media = if (ready) {
            val (read, write) = ParcelFileDescriptor.createPipe()
            source.set(read)
            feed.pump(fetched!!, ParcelFileDescriptor.AutoCloseOutputStream(write))
            Media(engine, read.fileDescriptor).apply {
                addOption(":demux=ts")
                addOption(":file-caching=$FETCHED_CACHE_MS")
            }
        } else Media(engine, url.toUri()).apply {
            addOption(":network-caching=1000")
            addOption(":live-caching=1000")
            // The smallest picture the channel offers is enough at this size.
            addOption(":adaptive-logic=highest")
            addOption(":adaptive-maxheight=360")
        }
        val mode = settings.hwDecodingMode
        media.setHWDecoderEnabled(mode != HwDecodingMode.DISABLED, false)
        if (device.disableDirectRendering(mode)) media.addOption(":no-mediacodec-dr")
        media.addOption(":no-audio")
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
        dispose(old, pipe)
        pipe = null
    }

    private fun dispose(old: MediaPlayer, source: AtomicReference<ParcelFileDescriptor?>? = null) = closer.execute {
        runCatching { old.stop() }
        runCatching { old.release() }
        // Also ends the download that writes into it.
        runCatching { source?.getAndSet(null)?.close() }
    }

    fun release() {
        if (released) return
        stop()
        released = true
        fetcher.execute(feed::clear)
        fetcher.shutdown()
        // Players still closing keep the engine alive until they are done.
        worker.execute { runCatching { vlc?.release() }; vlc = null }
        worker.shutdown()
    }

    private companion object {
        /** The data is already here, so there is little to wait for. */
        const val FETCHED_CACHE_MS = 150
    }
}

/** Reports the first picture when it is drawn; the player's own events come up to a quarter of a second later. */
private fun View.onFirstPicture(action: () -> Unit) {
    val texture = findTexture(this) ?: return
    val inner = texture.surfaceTextureListener ?: return
    var waiting = true
    texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener by inner {
        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
            inner.onSurfaceTextureUpdated(surface)
            if (waiting) { waiting = false; action() }
        }
    }
}

private fun findTexture(view: View): TextureView? = when (view) {
    is TextureView -> view
    is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findTexture(view.getChildAt(it)) }
    else -> null
}
