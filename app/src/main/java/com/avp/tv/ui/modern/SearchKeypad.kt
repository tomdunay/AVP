package com.avp.tv.ui.modern

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*
import com.avp.tv.R
import com.avp.tv.i18n.str
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface

private val KEY_ROWS = ("abcdefghijklmnopqrstuvwxyz" + "1234567890").toList().chunked(6)

/** Letters beside the results, because the keyboards of some TVs cover the whole screen. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SearchKeypad(query: String, placeholder: String, modifier: Modifier, onEdit: ((String) -> String) -> Unit, onSystemKeyboard: () -> Unit) {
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
        Arrangement.spacedBy(6.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 46.dp).background(AvpColors.Surface, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = AvpColors.TextSecondary)
            // The end of a long search is the part being typed.
            Text(query.ifEmpty { placeholder }, color = if (query.isEmpty()) AvpColors.TextSecondary else AvpColors.TextPrimary,
                style = if (query.isEmpty()) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                maxLines = if (query.isEmpty()) 2 else 1,
                overflow = if (query.isEmpty()) TextOverflow.Ellipsis else TextOverflow.StartEllipsis)
        }
        Column(Modifier.focusRestorer().focusGroup(), Arrangement.spacedBy(6.dp)) {
            for (row in KEY_ROWS) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                for (letter in row) Key(Modifier.weight(1f), letter.uppercase()) { type(letter.toString()) }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                Key(Modifier.weight(1f), str(R.string.key_space), Icons.Rounded.SpaceBar) { type(" ") }
                Key(Modifier.weight(1f), str(R.string.key_backspace), Icons.AutoMirrored.Rounded.Backspace, onHold = { onEdit { "" } }) {
                    onEdit { it.dropLast(1) }
                }
                Key(Modifier.weight(1f), str(R.string.key_keyboard), Icons.Rounded.Keyboard, onClick = onSystemKeyboard)
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Key(modifier: Modifier, label: String, icon: ImageVector? = null, onHold: (() -> Unit)? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        onClick = onClick, onLongClick = onHold, modifier = modifier.height(38.dp), shape = ClickableSurfaceDefaults.shape(shape),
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
