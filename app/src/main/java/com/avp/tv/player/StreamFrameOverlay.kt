package com.avp.tv.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceHolder
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlin.coroutines.resume
import kotlin.math.roundToInt

// Lives above the replaceable VLC view, scoped to one visible channel.
@Composable
internal fun StreamFrameOverlay(controller: VlcPlayerController) {
    val owner = LocalLifecycleOwner.current
    var cover by remember { mutableStateOf<Bitmap?>(null) }
    val opacity = remember { Animatable(1f) }
    LaunchedEffect(controller, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val sampler = StreamSampler(controller, this) { frame ->
                opacity.snapTo(1f)
                cover = frame
                try {
                    withTimeoutOrNull(3000) {
                        while (!ready()) delay(80)
                    }
                    opacity.animateTo(0f, tween(120))
                } finally {
                    cover = null
                }
            }
            sampler.run()
        }
    }
    cover?.let {
        Image(it.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer { alpha = opacity.value })
    }
}

private class StreamSampler(
    val controller: VlcPlayerController,
    val scope: CoroutineScope,
    val show: suspend StreamSampler.(Bitmap) -> Unit
) : SurfaceHolder.Callback {
    private val handler = Handler(Looper.getMainLooper())
    private var holder: SurfaceHolder? = null
    private var cached: Bitmap? = null
    private var coverJob: Job? = null
    private var generation = 0
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var sampledAt = 0L
    private var width = 0
    private var height = 0

    private fun bridge() {
        generation++
        val picture = cached ?: return
        cached = null
        if (SystemClock.elapsedRealtime() - sampledAt > 1500) return
        wake.trySend(Unit)
        coverJob?.cancel()
        coverJob = scope.launch { show(picture) }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) = bridge()
    override fun surfaceCreated(holder: SurfaceHolder) = Unit
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (this.width > 0 && (this.width != width || this.height != height)) bridge()
        this.width = width
        this.height = height
    }

    suspend fun run() {
        controller.onVideoOutputLost = ::bridge
        var spare: Bitmap? = null
        try {
            while (scope.isActive) {
                val view = controller.videoSurface()
                if (holder !== view?.holder) {
                    holder?.removeCallback(this)
                    holder = view?.holder
                    holder?.addCallback(this)
                    width = holder?.surfaceFrame?.width() ?: 0
                    height = holder?.surfaceFrame?.height() ?: 0
                }
                val state = controller.uiState.value
                if (view != null && state.isPlaying && !state.isBuffering && view.isShown) {
                    val scale = 512f / maxOf(view.width, view.height)
                    val w = (view.width * scale).roundToInt().coerceAtLeast(1)
                    val h = (view.height * scale).roundToInt().coerceAtLeast(1)
                    val target = spare?.takeIf { it.width == w && it.height == h }
                        ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val before = generation
                    if (copyPicture(view.holder, target) && before == generation &&
                        controller.videoSurface() === view) {
                        spare = cached
                        cached = target
                        sampledAt = SystemClock.elapsedRealtime()
                    } else spare = target
                }
                if (coverJob?.isActive == true) delay(80)
                else if (withTimeoutOrNull(750) { wake.receive() } != null) delay(80)
            }
        } finally {
            controller.onVideoOutputLost = null
            holder?.removeCallback(this)
        }
    }

    fun ready() = cached != null

    // PixelCopy may block on a decoder fence. Keep it off the UI thread and never
    // write into a bitmap once it has been handed to Compose.
    private suspend fun copyPicture(source: SurfaceHolder, target: Bitmap) = withContext(Dispatchers.IO) {
        val surface = source.surface
        if (!surface.isValid) return@withContext false
        val copied = suspendCancellableCoroutine<Boolean> { result ->
            try {
                PixelCopy.request(surface, target, { result.resume(it == PixelCopy.SUCCESS) }, handler)
            } catch (_: IllegalArgumentException) {
                result.resume(false)
            }
        }
        copied && (1..7).any { x ->
            (1..5).any { y ->
                val rgb = target.getPixel(target.width * x / 8, target.height * y / 6)
                rgb and 0x00e0e0e0 != 0
            }
        }
    }
}
