package com.avp.tv.player

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.i18n.str
import com.avp.tv.ui.iptv.ChannelMark
import com.avp.tv.ui.iptv.ListLine
import com.avp.tv.ui.iptv.ListMuted
import com.avp.tv.ui.iptv.ListTile
import com.avp.tv.ui.iptv.channelCount
import com.avp.tv.ui.theme.AvpColors

internal fun guideInitialScrollIndex(currentIndex: Int, size: Int): Int {
    if (size <= 0 || currentIndex !in 0 until size) return 0
    return (currentIndex - 2).coerceAtLeast(0)
}

internal fun formatGuideNumber(index: Int, uri: String, numbers: Map<String, Int>): String {
    val num = numbers[uri] ?: (index + 1)
    return if (num < 100) num.toString().padStart(2, '0') else num.toString()
}

@Composable
internal fun ChannelGuideDrawer(
    playlist: List<NetworkFileItem>,
    currentIndex: Int,
    channelListName: String?,
    channelNumbers: Map<String, Int>,
    onSelectChannel: (Int) -> Unit,
    onSwitchChannelList: () -> Unit,
    onDismiss: () -> Unit
) {
    val targetIndex = if (currentIndex in playlist.indices) currentIndex else 0
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = guideInitialScrollIndex(currentIndex, playlist.size)
    )
    val initialFocus = remember { FocusRequester() }
    val drawerShape = RoundedCornerShape(24.dp)
    // The guide can open while OK is still held; the rest of that press must not pick a channel.
    val okPressedHere = remember { booleanArrayOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f))
                    )
                )
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0 &&
                        isGuideKey(native.keyCode)
                    ) {
                        onDismiss()
                        true
                    } else if (isOkKey(native.keyCode)) {
                        if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) okPressedHere[0] = true
                        !okPressedHere[0]
                    } else {
                        false
                    }
                }
                .padding(16.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            // Tapping the live video area to the left dismisses the drawer on touchscreens.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
            )

            Column(
                modifier = Modifier
                    .widthIn(max = 410.dp)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .clip(drawerShape)
                    .background(Color(0xEB121824))
                    .border(1.dp, ListLine, drawerShape)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LiveTv,
                        contentDescription = null,
                        tint = HudAccent,
                        modifier = Modifier.size(26.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = channelListName ?: str(R.string.channel_guide),
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = if (currentIndex < 0 && channelListName != null) {
                            "${channelCount(playlist.size)} · ${str(R.string.channel_list_outside)}"
                        } else {
                            channelCount(playlist.size)
                        }
                        Text(
                            text = meta,
                            color = ListMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    ListTile(onClick = {
                        onDismiss()
                        onSwitchChannelList()
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.List,
                            contentDescription = str(R.string.channel_lists),
                            tint = HudAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    ListTile(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = str(R.string.action_close),
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    itemsIndexed(
                        items = playlist,
                        key = { index, item -> "${index}:${item.fullUri}" }
                    ) { index, item ->
                        val isPlaying = index == currentIndex
                        val numberLabel = formatGuideNumber(index, item.fullUri, channelNumbers)
                        ListTile(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (index == targetIndex) Modifier.focusRequester(initialFocus) else Modifier)
                                .semantics { selected = isPlaying },
                            marked = isPlaying,
                            onClick = {
                                if (!isPlaying) onSelectChannel(index)
                                onDismiss()
                            }
                        ) {
                            Text(
                                text = numberLabel,
                                color = if (isPlaying) AvpColors.PrimaryGlow else ListMuted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(32.dp)
                            )
                            ChannelMark(item)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (item.path.isNotBlank() && !item.path.contains("://")) {
                                    Text(
                                        text = item.path,
                                        color = ListMuted,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (isPlaying) {
                                Spacer(Modifier.width(4.dp))
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .background(AvpColors.Secondary, CircleShape)
                                )
                            }
                        }
                    }
                }
            }
        }

        LaunchedEffect(playlist.size, targetIndex) {
            if (playlist.isNotEmpty()) {
                withFrameNanos { }
                runCatching { initialFocus.requestFocus() }
            }
        }
    }
}

/** The button with the TV picture on Fire TV remotes. Its code is Amazon's own, so it is looked up by name. */
private val fireTvGuideKey by lazy { KeyEvent.keyCodeFromString("KEYCODE_LIVE_TV") }

internal fun isGuideKey(code: Int) = code == KeyEvent.KEYCODE_GUIDE || code == KeyEvent.KEYCODE_TV_CONTENTS_MENU ||
    (code != KeyEvent.KEYCODE_UNKNOWN && code == fireTvGuideKey)
