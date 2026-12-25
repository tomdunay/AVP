package com.avp.tv.ui.modern

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.player.PreviewPlayer
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.delay
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.abs

/** A television or a TV stick, as opposed to a tablet or phone. */
internal val Context.isTv: Boolean
    get() = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)

/** The highlighted channel, reported by whichever page shows it. */
internal class PreviewTarget {
    var url by mutableStateOf<String?>(null)
    var bounds by mutableStateOf(Rect.Zero)

    /** Every channel on the page, to know which ones are a step away. */
    val places = HashMap<String, LayoutCoordinates>()

    /** The channels one step from the highlighted one; those in the direction of the last step first. */
    fun neighbors(from: Rect): List<String> {
        val own = url ?: return emptyList()
        val here = places[own]?.takeIf { it.isAttached }?.boundsInRoot()?.center ?: return emptyList()
        val step = here - from.center
        return places.mapNotNull { (other, place) ->
            if (other == own || !place.isAttached) null else other to (place.boundsInRoot().center - here)
        }.groupBy { (_, away) -> if (abs(away.x) > abs(away.y)) (if (away.x > 0) 0 else 1) else (if (away.y > 0) 2 else 3) }
            .values.mapNotNull { side -> side.minByOrNull { it.second.getDistanceSquared() } }
            .sortedByDescending { (_, away) -> (away.x * step.x + away.y * step.y) / away.getDistance().coerceAtLeast(1f) }
            .map { it.first }.take(NEIGHBORS)
    }
}

/** Null where there are no previews: on tablets, in the classic layout, or when switched off. */
internal val LocalPreviewTarget = staticCompositionLocalOf<PreviewTarget?> { null }

/** Plays the live channel at [url] in the corner while this item stays highlighted. */
@Composable
internal fun Modifier.previewed(url: String?): Modifier {
    val target = LocalPreviewTarget.current ?: return this
    if (url == null) return this
    val place = remember(url) { arrayOfNulls<LayoutCoordinates>(1) }
    var focused by remember(url) { mutableStateOf(false) }
    fun report() { place[0]?.takeIf { it.isAttached }?.let { target.bounds = it.boundsInRoot() } }
    DisposableEffect(target, url) {
        onDispose {
            if (focused && target.url == url) target.url = null
            if (target.places[url] === place[0]) target.places.remove(url)
        }
    }
    return onGloballyPositioned { place[0] = it; target.places[url] = it; if (focused) report() }.onFocusChanged {
        focused = it.hasFocus
        if (it.hasFocus) { target.url = url; report() } else if (target.url == url) target.url = null
    }
}

/** Long enough to walk past channels without starting a player for each. */
private const val REST_MS = 200L

/** With the button held down, the highlight moves on faster than this. */
private const val PASSING_MS = 80L

/** More would take the connection from the channel being shown. */
private const val NEIGHBORS = 3

/** The highlighted channel comes first. */
private const val NEIGHBORS_AFTER_MS = 300L

/** A forgotten preview must not use the connection all night. */
private const val LONGEST_MS = 2 * 60_000L

/** The muted preview in a lower corner, away from the highlighted channel. */
@Composable
internal fun BoxWithConstraintsScope.ChannelPreview(target: PreviewTarget, settings: AppSettings) {
    val context = LocalContext.current
    // Dialogs and the system's own screens take the window focus away.
    val url = target.url.takeIf { LocalWindowInfo.current.isWindowFocused }
    val player = remember { PreviewPlayer(context, settings) }
    DisposableEffect(player) { onDispose { player.release() } }
    var playing by remember { mutableStateOf<String?>(null) }
    val since = remember { LongArray(1) }
    val lastBounds = remember { arrayOf(Rect.Zero) }
    LaunchedEffect(url) {
        playing = null
        since[0] = SystemClock.elapsedRealtime()
        if (url == null) {
            // Nothing highlighted for a while: let go of what was fetched.
            delay(REST_MS * 5)
            return@LaunchedEffect player.fetchNext(emptyList())
        }
        player.prepare()
        val from = lastBounds[0]
        lastBounds[0] = target.bounds
        delay(PASSING_MS)
        player.fetch(url)
        delay(REST_MS - PASSING_MS)
        playing = url
        delay(NEIGHBORS_AFTER_MS)
        player.fetchNext(target.neighbors(from))
        delay(LONGEST_MS)
        playing = null
    }
    val shown = playing ?: return
    val width = 272.dp
    val height = 153.dp
    val margin = 24.dp
    val onLeft = with(LocalDensity.current) {
        val corner = Rect(maxWidth.toPx() - (width + margin).toPx(), maxHeight.toPx() - (height + margin).toPx(), maxWidth.toPx(), maxHeight.toPx())
        // A list row spans the page: its name is on the left, so the right corner hides less.
        target.bounds.overlaps(corner) && target.bounds.width < maxWidth.toPx() * 0.7f
    }
    key(shown) {
        var started by remember { mutableStateOf(false) }
        val alpha by animateFloatAsState(if (started) 1f else 0f, tween(120), label = "preview")
        val shape = RoundedCornerShape(12.dp)
        // Nothing shows until there is a picture, so a channel that is off leaves no black box behind.
        Box(Modifier.align(if (onLeft) Alignment.BottomStart else Alignment.BottomEnd).padding(margin).size(width, height)
            .graphicsLayer { this.alpha = alpha }.clip(shape).background(Color.Black).border(2.dp, AvpColors.PrimaryGlow, shape)) {
            AndroidView(
                factory = { VLCVideoLayout(it).apply { isFocusable = false; player.play(this, shown) {
                    if (!started) Log.i("AvpPreview", "Picture after ${SystemClock.elapsedRealtime() - since[0]} ms")
                    started = true
                } } },
                modifier = Modifier.fillMaxSize().padding(2.dp).clip(shape),
                onRelease = { player.stop() }
            )
        }
    }
}
