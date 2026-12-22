package com.avp.tv.ui.iptv

import android.view.KeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.i18n.str
import com.avp.tv.player.HudAccent
import com.avp.tv.ui.theme.AvpColors
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val cardHeight = 70.dp
private val gap = 8.dp

// Keep slots stable while previewing a move. Save only once, when the user drops it.
private fun sourceAt(slot: Int, from: Int, to: Int) = when {
    slot == to -> from
    from < to && slot in from until to -> slot + 1
    from > to && slot in (to + 1)..from -> slot - 1
    else -> slot
}

@Composable
internal fun ChannelOrder(
    channels: List<NetworkFileItem>, logos: Map<String, String>, moving: Boolean,
    setMoving: (Boolean) -> Unit, move: (String, Int) -> Unit, remove: (String) -> Unit
) {
    val list = rememberLazyListState()
    val density = LocalDensity.current
    val pitch = with(density) { (cardHeight + gap).toPx() }
    var from by remember { mutableIntStateOf(0) }
    var target by remember { mutableIntStateOf(0) }
    var dragY by remember { mutableStateOf<Float?>(null) }
    val focus = remember { FocusRequester() }
    val dragging by remember { derivedStateOf { dragY != null } }
    val preview = moving || dragging
    fun finish() {
        if (target != from) move(channels[from].fullUri, target - from)
        setMoving(false)
        dragY = null
    }
    fun updateDrop(y: Float) {
        dragY = y
        target = (list.firstVisibleItemIndex + ((list.firstVisibleItemScrollOffset + y) / pitch).toInt())
            .coerceIn(channels.indices)
    }
    LaunchedEffect(dragging) {
        while (true) {
            val y = dragY ?: break
            val bottom = list.layoutInfo.viewportEndOffset
            val edge = pitch * .6f
            val speed = when {
                y < edge -> y - edge
                y > bottom - edge -> y - bottom + edge
                else -> 0f
            }
            if (speed != 0f && list.scrollBy(speed * .2f) != 0f) updateDrop(dragY ?: break)
            withFrameNanos { }
        }
    }
    LaunchedEffect(moving, target) {
        if (!moving) return@LaunchedEffect
        val info = list.layoutInfo
        val slot = info.visibleItemsInfo.firstOrNull { it.index == target }
        if (slot == null) list.scrollToItem(target)
        else if (slot.offset < 0) list.scrollBy(slot.offset.toFloat())
        else if (slot.offset + slot.size > info.viewportEndOffset)
            list.scrollBy((slot.offset + slot.size - info.viewportEndOffset).toFloat())
        withFrameNanos { }
        focus.requestFocus()
    }

    Box(Modifier.fillMaxSize().clip(ListShape)
        .onPreviewKeyEvent { event ->
            if (!moving) return@onPreviewKeyEvent false
            val key = event.nativeKeyEvent
            if (key.action == KeyEvent.ACTION_DOWN) {
                when (key.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT -> target = (target - 1).coerceAtLeast(0)
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> target = (target + 1).coerceAtMost(channels.lastIndex)
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                        if (key.repeatCount == 0) finish()
                    KeyEvent.KEYCODE_BACK -> setMoving(false)
                    else -> return@onPreviewKeyEvent false
                }
            }
            true
        }
        .pointerInput(channels, pitch, moving) {
            if (moving) return@pointerInput
            // Only the grip captures a drag. A swipe on the rest of a card scrolls normally.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (down.position.x > 56.dp.toPx()) return@awaitEachGesture
                val row = list.layoutInfo.visibleItemsInfo.firstOrNull {
                    down.position.y >= it.offset && down.position.y < it.offset + it.size
                } ?: return@awaitEachGesture
                down.consume()
                from = row.index
                target = from
                dragY = down.position.y
                try {
                    if (verticalDrag(down.id) { change ->
                        change.consume()
                        updateDrop(change.position.y.coerceIn(0f, size.height.toFloat()))
                    }) finish()
                } finally {
                    dragY = null
                }
            }
        }) {
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(gap),
            modifier = Modifier.fillMaxSize()) {
            items(channels.size) { index ->
                val item = channels[if (preview) sourceAt(index, from, target) else index]
                val lifted = moving && index == target
                var focused by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()
                var hold by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                val label = str(R.string.channel_list_move, item.name)
                val control = Modifier.fillMaxHeight()
                    .then(if (lifted) Modifier.focusRequester(focus) else Modifier)
                    .onFocusChanged {
                        focused = it.isFocused
                        if (!focused) hold?.cancel()
                    }
                    .onPreviewKeyEvent { event ->
                        val key = event.nativeKeyEvent
                        if (key.keyCode != KeyEvent.KEYCODE_DPAD_CENTER && key.keyCode != KeyEvent.KEYCODE_ENTER &&
                            key.keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) return@onPreviewKeyEvent false
                        if (key.action == KeyEvent.ACTION_UP) hold?.cancel()
                        else if (key.repeatCount == 0 && !preview && channels.size > 1) {
                            hold = scope.launch {
                                delay(420)
                                from = index
                                target = index
                                setMoving(true)
                            }
                        }
                        true
                    }
                    .semantics { contentDescription = label }.focusable()
                ChannelCard(item, index, logos[item.fullUri], focused, lifted,
                    invisible = dragging && index == target, control = control,
                    remove = { if (!preview) remove(item.fullUri) })
            }
        }
        if (dragging) {
            Box(Modifier.offset { IntOffset(0, ((dragY ?: 0f) - pitch / 2).roundToInt()) }) {
                val item = channels[from]
                ChannelCard(item, target, logos[item.fullUri], false, true,
                    control = Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun ChannelCard(
    item: NetworkFileItem, index: Int, logo: String?, focused: Boolean, lifted: Boolean,
    invisible: Boolean = false, control: Modifier, remove: (() -> Unit)? = null
) {
    val color by animateColorAsState(when {
        lifted -> Color(0xFF1D3B6E)
        focused -> AvpColors.SurfaceFocused
        else -> ListPanel
    }, tween(125), label = "Channel highlight")
    Row(Modifier.fillMaxWidth().height(cardHeight).graphicsLayer { alpha = if (invisible) 0f else 1f }
        .background(color, ListShape).border(if (lifted || focused) 2.dp else 1.dp,
            if (lifted || focused) HudAccent else ListLine, ListShape).padding(end = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).then(control), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.DragHandle, null, Modifier.width(48.dp), tint = if (lifted) HudAccent else ListMuted)
            Text((index + 1).toString().padStart(2, '0'), Modifier.width(38.dp), color = HudAccent,
                fontSize = 14.sp, fontWeight = FontWeight.Bold)
            ChannelMark(item, logo)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(item.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                if (item.path.isNotBlank() && !item.path.contains("://")) Text(item.path, color = ListMuted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
            }
        }
        if (remove != null) ListTile(onClick = remove) {
            Icon(Icons.Rounded.RemoveCircleOutline, str(R.string.action_remove), Modifier.size(21.dp),
                tint = AvpColors.Danger)
        }
    }
}
