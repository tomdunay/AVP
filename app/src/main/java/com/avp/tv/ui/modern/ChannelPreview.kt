package com.avp.tv.ui.modern

import android.content.Context
import android.content.pm.PackageManager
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

/** A television or a TV stick, as opposed to a tablet or phone. */
internal val Context.isTv: Boolean
    get() = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)

/** The highlighted channel, reported by whichever page shows it. */
internal class PreviewTarget {
    var url by mutableStateOf<String?>(null)
    var bounds by mutableStateOf(Rect.Zero)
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
    DisposableEffect(target, url) { onDispose { if (focused && target.url == url) target.url = null } }
    return onGloballyPositioned { place[0] = it; if (focused) report() }.onFocusChanged {
        focused = it.hasFocus
        if (it.hasFocus) { target.url = url; report() } else if (target.url == url) target.url = null
    }
}

/** Long enough to walk past channels without opening their streams; the stream itself needs over a second. */
private const val REST_MS = 300L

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
    LaunchedEffect(url) {
        playing = null
        if (url == null) return@LaunchedEffect
        player.prepare()
        delay(REST_MS)
        playing = url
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
                factory = { VLCVideoLayout(it).apply { isFocusable = false; player.play(this, shown) { started = true } } },
                modifier = Modifier.fillMaxSize().padding(2.dp).clip(shape),
                onRelease = { player.stop() }
            )
        }
    }
}
