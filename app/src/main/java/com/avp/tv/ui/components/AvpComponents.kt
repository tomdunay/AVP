package com.avp.tv.ui.components

import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.i18n.str
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface

val AVP_ALPHABET: List<Char> = listOf('#') + ('A'..'Z').toList()

/** Single-line text field in the app style; [password] masks the input. */
@Composable
fun AvpTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    password: Boolean = false
) = OutlinedTextField(
    value = value,
    onValueChange = onValueChange,
    label = { Text(label) },
    singleLine = true,
    visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
    colors = avpOutlinedTextFieldColors(),
    modifier = modifier
)

@Composable
fun avpOutlinedTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = AvpColors.TextPrimary,
    unfocusedTextColor = AvpColors.TextPrimary,
    focusedBorderColor = AvpColors.Primary,
    unfocusedBorderColor = AvpColors.Divider,
    cursorColor = AvpColors.Primary,
    focusedContainerColor = AvpColors.Surface,
    unfocusedContainerColor = AvpColors.Surface
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AvpIconPill(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = AvpColors.TextPrimary,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AvpColors.SurfaceElevated,
            focusedContainerColor = AvpColors.Primary,
            contentColor = tint,
            focusedContentColor = Color.White
        ),
        modifier = Modifier.size(40.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(imageVector = icon, contentDescription = contentDescription, modifier = Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AvpTextPill(
    icon: ImageVector,
    label: String,
    tint: Color = AvpColors.TextPrimary,
    primary: Boolean = false,
    focusedContainerColor: Color = if (primary) AvpColors.PrimaryGlow else AvpColors.Primary,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) AvpColors.Primary else AvpColors.SurfaceElevated,
            focusedContainerColor = focusedContainerColor,
            contentColor = if (primary) Color.White else tint,
            focusedContentColor = Color.White
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text = label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AvpRowIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = AvpColors.TextSecondary,
    focusedContainerColor: Color = AvpColors.Primary,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AvpColors.SurfaceElevated,
            focusedContainerColor = focusedContainerColor,
            contentColor = tint,
            focusedContentColor = Color.White
        ),
        modifier = Modifier.size(48.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(imageVector = icon, contentDescription = contentDescription, modifier = Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AvpDialogContainer(
    width: Dp = 440.dp,
    verticalSpacing: Dp = 12.dp,
    padding: Dp = 24.dp,
    border: BorderStroke? = null,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = modifier
                .width(width)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .then(if (border != null) Modifier.border(border, RoundedCornerShape(18.dp)) else Modifier)
                .padding(padding),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing),
            content = content
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AvpDialogButton(
    label: String,
    primary: Boolean = false,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = when {
                danger -> AvpColors.Danger.copy(alpha = 0.22f)
                primary -> AvpColors.Primary
                else -> AvpColors.Surface
            },
            focusedContainerColor = when {
                danger -> AvpColors.Danger
                primary -> AvpColors.PrimaryGlow
                else -> AvpColors.Primary
            },
            contentColor = when {
                danger -> AvpColors.Danger
                primary -> Color.White
                else -> AvpColors.TextPrimary
            },
            focusedContentColor = Color.White
        ),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(text = label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AvpContextDialog(
    title: String,
    scrollActions: Boolean = false,
    width: Dp = 420.dp,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.(firstItemFocus: FocusRequester) -> Unit
) {
    // Guard against the trailing ACTION_UP from the user's long-press OK key
    // accidentally triggering the first menu item the moment the dialog opens.
    var hasSeenFreshKeyDown by remember { mutableStateOf(false) }
    val firstItemFocus = remember { FocusRequester() }

    AvpDialogContainer(
        width = width,
        verticalSpacing = 10.dp,
        onDismiss = onDismiss,
        modifier = Modifier.onPreviewKeyEvent { keyEvent ->
            val native = keyEvent.nativeKeyEvent
            val isSelectKey = native.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                native.keyCode == KeyEvent.KEYCODE_ENTER ||
                native.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
            if (isSelectKey) {
                when (native.action) {
                    KeyEvent.ACTION_DOWN -> {
                        if (native.repeatCount == 0) {
                            hasSeenFreshKeyDown = true
                        } else if (!hasSeenFreshKeyDown) {
                            return@onPreviewKeyEvent true
                        }
                    }
                    KeyEvent.ACTION_UP -> {
                        if (!hasSeenFreshKeyDown) {
                            return@onPreviewKeyEvent true
                        }
                    }
                }
            }
            false
        }
    ) {
        LaunchedEffect(firstItemFocus) { runCatching { firstItemFocus.requestFocus() } }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = AvpColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        if (scrollActions) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            content(firstItemFocus)
        } else content(firstItemFocus)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AvpDialogActionRow(
    icon: ImageVector,
    label: String,
    tint: Color? = null,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (danger) AvpColors.Danger.copy(alpha = 0.14f) else AvpColors.Surface,
            focusedContainerColor = if (danger) AvpColors.Danger else AvpColors.Primary,
            contentColor = tint ?: if (danger) AvpColors.Danger else AvpColors.TextPrimary,
            focusedContentColor = Color.White
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(text = label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AvpConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String = str(R.string.yes_delete),
    icon: ImageVector = Icons.Rounded.DeleteForever,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { cancelFocus.requestFocus() }
    }

    AvpDialogContainer(width = 460.dp, verticalSpacing = 14.dp, onDismiss = onDismiss) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = AvpColors.Danger,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = AvpColors.TextPrimary
            )
        }

        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = AvpColors.TextSecondary
        )

        Spacer(Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AvpDialogButton(
                label = str(R.string.action_cancel),
                modifier = Modifier.weight(1f).focusRequester(cancelFocus),
                onClick = onDismiss
            )
            AvpDialogButton(
                label = confirmLabel,
                danger = true,
                modifier = Modifier.weight(1f),
                onClick = onConfirm
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AvpAlphabetRail(
    letterIndexMap: Map<Char, Int>,
    onJumpToLetter: (Char, Int) -> Unit
) {
    val activeLetters = remember(letterIndexMap) {
        AVP_ALPHABET.filter { letterIndexMap.containsKey(it) }
    }
    LazyColumn(
        modifier = Modifier
            .width(34.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(10.dp))
            .background(AvpColors.Surface.copy(alpha = 0.7f))
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        itemsIndexed(activeLetters, key = { _, ch -> ch }) { _, letter ->
            val targetIdx = letterIndexMap[letter] ?: 0
            Surface(
                onClick = { onJumpToLetter(letter, targetIdx) },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = Color.Transparent,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = AvpColors.TextSecondary,
                    focusedContentColor = Color.White
                ),
                modifier = Modifier
                    .size(26.dp)
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            onJumpToLetter(letter, targetIdx)
                        }
                    }
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = letter.toString(),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun AvpSearchBar(
    visible: Boolean,
    query: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default,
    keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default,
    focusRequester: FocusRequester? = null,
    onQueryChange: (String) -> Unit
) {
    AnimatedVisibility(visible = visible) {
        // On a remote, opening the filter must move focus into the field or the user
        // has to guess that they need to press Down first.
        LaunchedEffect(visible) {
            if (visible) focusRequester?.let { runCatching { it.requestFocus() } }
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            placeholder = { Text(placeholder, color = AvpColors.TextMuted) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = AvpColors.TextSecondary) },
            singleLine = true,
            colors = avpOutlinedTextFieldColors(),
            modifier = modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        )
    }
}

@Composable
fun AvpEmptyStateCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(AvpColors.Surface)
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(40.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
        }
    }
}

@Composable
fun AvpErrorState(
    title: String,
    message: String,
    onRetry: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(AvpColors.Surface)
                .padding(28.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = AvpColors.Danger)
            Spacer(Modifier.height(8.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = AvpColors.TextSecondary)
            Spacer(Modifier.height(16.dp))
            AvpTextPill(icon = Icons.Rounded.Refresh, label = str(R.string.action_retry), onClick = onRetry)
        }
    }
}
