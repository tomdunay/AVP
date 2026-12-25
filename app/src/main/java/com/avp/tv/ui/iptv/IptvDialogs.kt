package com.avp.tv.ui.iptv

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.avp.tv.R
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpContextDialog
import com.avp.tv.ui.components.AvpDialogActionRow
import com.avp.tv.ui.theme.AvpColors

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
