package com.avp.tv.ui.modern

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*
import com.avp.tv.R
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpContextDialog
import com.avp.tv.ui.components.AvpDialogActionRow
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface

private val KEY_ROWS = ("abcdefghijklmnopqrstuvwxyz" + "1234567890").toList().chunked(6)

/** Letters beside the results, because the keyboards of some TVs cover the whole screen. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SearchKeypad(query: String, placeholder: String, modifier: Modifier, onEdit: ((String) -> String) -> Unit) {
    // Edits apply to the text as it is by then: fast keys arrive before [query] is drawn again.
    fun type(text: String) = onEdit { (it + text).trimStart() }
    Column(
        // A real keyboard, or the one in a phone's remote app, types straight into the search.
        modifier.onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            val char = key.unicodeChar.takeIf { it >= ' '.code && !key.isCtrlPressed }?.toChar()
            when {
                key.keyCode == KeyEvent.KEYCODE_DEL -> { if (key.action == KeyEvent.ACTION_DOWN) onEdit { it.dropLast(1) }; true }
                char != null -> { if (key.action == KeyEvent.ACTION_DOWN) type(char.toString()); true }
                else -> false
            }
        },
        Arrangement.spacedBy(5.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 42.dp).background(AvpColors.Surface, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = AvpColors.TextSecondary)
            // The end of a long search is the part being typed.
            Text(query.ifEmpty { placeholder }, color = if (query.isEmpty()) AvpColors.TextSecondary else AvpColors.TextPrimary,
                style = if (query.isEmpty()) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                maxLines = if (query.isEmpty()) 2 else 1,
                overflow = if (query.isEmpty()) TextOverflow.Ellipsis else TextOverflow.StartEllipsis)
        }
        Column(Modifier.focusRestorer().focusGroup(), Arrangement.spacedBy(5.dp)) {
            for (row in KEY_ROWS) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) {
                for (letter in row) Key(Modifier.weight(1f), letter.uppercase()) { type(letter.toString()) }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) {
                Key(Modifier.weight(1f), str(R.string.key_space), Icons.Rounded.SpaceBar) { type(" ") }
                Key(Modifier.weight(1f), str(R.string.key_backspace), Icons.AutoMirrored.Rounded.Backspace, onHold = { onEdit { "" } }) {
                    onEdit { it.dropLast(1) }
                }
            }
        }
    }
}

/** Earlier searches below the letters, the newest first. */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun SearchHistory(searches: List<String>, modifier: Modifier, onRemove: (String) -> Unit, onClear: () -> Unit, onSearch: (String) -> Unit) {
    var held by remember { mutableStateOf<String?>(null) }
    var removed by remember { mutableStateOf(false) }
    val entries = remember { FocusRequester() }
    held?.let { text ->
        AvpContextDialog(text, onDismiss = { held = null }) { first ->
            AvpDialogActionRow(Icons.Rounded.Delete, str(R.string.remove_search), modifier = Modifier.focusRequester(first)) {
                held = null; removed = true; onRemove(text)
            }
        }
    }
    // The highlighted entry is gone: stay in the list.
    LaunchedEffect(searches) {
        if (!removed) return@LaunchedEffect
        removed = false
        withFrameNanos { }
        runCatching { entries.requestFocus() }
    }
    val shape = RoundedCornerShape(8.dp)
    val list = rememberLazyGridState()
    // A search made again moves to the front.
    LaunchedEffect(searches.firstOrNull()) { list.scrollToItem(0) }

    @Composable
    fun entry(text: String, modifier: Modifier, icon: ImageVector, onHold: (() -> Unit)? = null, onClick: () -> Unit) = Surface(
        onClick = onClick, onLongClick = onHold, modifier = modifier.height(32.dp), shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        colors = ClickableSurfaceDefaults.colors(containerColor = AvpColors.Surface, focusedContainerColor = AvpColors.Primary,
            contentColor = AvpColors.TextPrimary, focusedContentColor = Color.White)
    ) {
        Row(Modifier.fillMaxHeight().padding(horizontal = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    @Suppress("DEPRECATION")
    Column(
        // Down from the letters must not land on the button that removes everything.
        modifier.focusProperties { enter = { if (it == FocusDirection.Down) entries else FocusRequester.Default } }.focusGroup().padding(top = 8.dp),
        Arrangement.spacedBy(4.dp)
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(str(R.string.recent_searches), Modifier.weight(1f), color = AvpColors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            entry(str(R.string.clear_searches), Modifier, Icons.Rounded.DeleteSweep, onClick = onClear)
        }
        LazyVerticalGrid(GridCells.Fixed(2), Modifier.focusRequester(entries).focusGroup().fillMaxWidth().weight(1f), list, PaddingValues(top = 2.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            items(searches) { text -> entry(text, Modifier.fillMaxWidth(), Icons.Rounded.History, { held = text }) { onSearch(text) } }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Key(modifier: Modifier, label: String, icon: ImageVector? = null, onHold: (() -> Unit)? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        onClick = onClick, onLongClick = onHold, modifier = modifier.height(34.dp), shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(containerColor = AvpColors.SurfaceElevated, focusedContainerColor = AvpColors.Primary,
            contentColor = AvpColors.TextPrimary, focusedContentColor = Color.White),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = shape))
    ) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            if (icon != null) Icon(icon, label, Modifier.size(20.dp)) else Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}
