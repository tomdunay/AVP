package com.avp.tv.ui.iptv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpContextDialog
import com.avp.tv.ui.components.AvpDialogActionRow
import com.avp.tv.ui.components.AvpDialogButton
import com.avp.tv.ui.components.AvpDialogContainer
import com.avp.tv.ui.components.AvpTextField
import com.avp.tv.ui.theme.AvpColors

@Composable
internal fun AddM3uDialog(
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit
) {
    var url by remember { mutableStateOf("") }

    AvpDialogContainer(width = 500.dp, verticalSpacing = 14.dp, onDismiss = onDismiss) {
        Text(str(R.string.add_custom_m3u), style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)
        AvpTextField(url, { url = it }, str(R.string.field_m3u_url))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            AvpDialogButton(label = str(R.string.action_cancel), onClick = onDismiss)
            Spacer(Modifier.width(10.dp))
            AvpDialogButton(
                label = str(R.string.action_import),
                primary = true,
                onClick = {
                    val trimmed = url.trim()
                    val parsed = runCatching { trimmed.toUri() }.getOrNull()
                    if (parsed?.scheme?.lowercase() in setOf("http", "https") && !parsed?.host.isNullOrBlank()) {
                        onAdd(trimmed)
                    }
                }
            )
        }
    }
}

@Composable
internal fun ChannelContextDialog(
    title: String,
    pinLabel: String,
    isPinnedTop: Boolean,
    favoriteLabel: String,
    isFavorite: Boolean,
    hideLabel: String? = null,
    isHidden: Boolean = false,
    onDismiss: () -> Unit,
    onTogglePinTop: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToList: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onToggleHide: (() -> Unit)? = null
) {
    AvpContextDialog(title = title, scrollActions = true, width = 440.dp, onDismiss = onDismiss) { firstFocus ->
        AvpDialogActionRow(
            icon = Icons.Rounded.PushPin,
            label = pinLabel,
            tint = if (isPinnedTop) AvpColors.PrimaryGlow else AvpColors.TextPrimary,
            modifier = Modifier.focusRequester(firstFocus),
            onClick = onTogglePinTop
        )
        AvpDialogActionRow(
            icon = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            label = favoriteLabel,
            tint = if (isFavorite) AvpColors.FavoriteGold else AvpColors.TextPrimary,
            onClick = onToggleFavorite
        )
        if (onAddToList != null) AvpDialogActionRow(
            Icons.Rounded.Add, str(R.string.add_channel_to_list), onClick = onAddToList
        )
        if (onEdit != null) AvpDialogActionRow(Icons.Rounded.LiveTv, "Number & health", onClick = onEdit)
        if (hideLabel != null && onToggleHide != null) {
            AvpDialogActionRow(
                icon = if (isHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                label = hideLabel,
                tint = if (isHidden) AvpColors.Secondary else AvpColors.TextSecondary,
                danger = !isHidden,
                onClick = onToggleHide
            )
        }
    }
}
