package com.avp.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.i18n.AppLanguage
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpDialogButton
import com.avp.tv.ui.components.AvpDialogContainer
import com.avp.tv.ui.components.AvpTextField
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface
import kotlinx.coroutines.delay

@Composable
internal fun SetPasswordDialog(
    hasExistingPassword: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onRemove: () -> Unit
) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AvpDialogContainer(width = 440.dp, verticalSpacing = 14.dp, onDismiss = onDismiss) {
        Text(
            text = str(if (hasExistingPassword) R.string.change_app_password else R.string.set_app_password),
            style = MaterialTheme.typography.headlineMedium,
            color = AvpColors.TextPrimary
        )
        Text(
            text = str(if (hasExistingPassword) R.string.password_keep_hint else R.string.set_app_password_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = AvpColors.TextSecondary
        )
        AvpTextField(password, { password = it; error = null }, str(R.string.password), password = true)
        if (password.isNotBlank()) {
            AvpTextField(confirmation, { confirmation = it; error = null }, str(R.string.password_confirm), password = true)
        }
        Text(
            text = str(R.string.password_forgot_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = AvpColors.TextMuted
        )
        error?.let {
            Text(text = it, style = MaterialTheme.typography.bodyMedium, color = AvpColors.Danger)
        }
        if (hasExistingPassword) {
            AvpDialogButton(
                label = str(R.string.password_remove),
                danger = true,
                modifier = Modifier.fillMaxWidth(),
                onClick = onRemove
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            AvpDialogButton(label = str(R.string.action_cancel), onClick = onDismiss)
            Spacer(Modifier.width(10.dp))
            AvpDialogButton(label = str(R.string.action_save), primary = true, onClick = {
                when {
                    password.isBlank() && hasExistingPassword -> onDismiss()
                    password.isBlank() -> onRemove()
                    password.length < 4 -> error = str(R.string.password_too_short)
                    password != confirmation -> error = str(R.string.password_mismatch)
                    else -> onSave(password)
                }
            })
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun LanguageDialog(
    currentTag: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val initialFocus = remember { FocusRequester() }
    AvpDialogContainer(
        width = 440.dp,
        verticalSpacing = 8.dp,
        modifier = Modifier.verticalScroll(rememberScrollState()),
        onDismiss = onDismiss
    ) {
        LaunchedEffect(Unit) {
            delay(50)
            runCatching { initialFocus.requestFocus() }
        }
        Text(text = str(R.string.language), style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)
        Spacer(Modifier.height(4.dp))
        AppLanguage.options.forEach { option ->
            val selected = option.tag == currentTag
            val label = option.nativeName.ifBlank { str(R.string.language_system_default) }
            Surface(
                onClick = { onSelect(option.tag) },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (selected) Modifier.focusRequester(initialFocus) else Modifier),
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (selected) AvpColors.Surface else Color.Transparent,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = AvpColors.TextPrimary,
                    focusedContentColor = Color.White
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (selected) Text("✓", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
