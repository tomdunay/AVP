package com.avp.tv.ui.favorites

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpDialogButton
import com.avp.tv.ui.components.AvpDialogContainer
import com.avp.tv.ui.components.avpOutlinedTextFieldColors
import com.avp.tv.ui.theme.AvpColors

@Composable
internal fun RenameFavoriteDialog(favorite: FavoriteEntity, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var text by remember(favorite.id) { mutableStateOf(favorite.alias) }
    AvpDialogContainer(width = 440.dp, verticalSpacing = 14.dp, onDismiss = onDismiss) {
        Text(str(R.string.rename_favorite), style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            colors = avpOutlinedTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            AvpDialogButton(label = str(R.string.action_cancel), onClick = onDismiss)
            Spacer(Modifier.width(10.dp))
            AvpDialogButton(
                label = str(R.string.action_save),
                primary = true,
                onClick = {
                    onRename(text)
                    onDismiss()
                }
            )
        }
    }
}
