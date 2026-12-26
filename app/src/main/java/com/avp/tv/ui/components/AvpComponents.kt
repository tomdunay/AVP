package com.avp.tv.ui.components

import com.avp.tv.ui.modern.isTv
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import com.avp.tv.ui.theme.LocalKeepFocus
import androidx.compose.foundation.focusGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/**
 * Single-line text field in the app style; [password] masks the input.
 * On a TV the highlight only passes over it: the keyboard opens with OK, so the fields below stay within reach.
 */
@Composable
fun AvpTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    password: Boolean = false
) {
    val context = LocalContext.current
    val onTv = remember { context.isTv }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var typing by remember { mutableStateOf(!onTv) }
    var pressed by remember { mutableStateOf(false) }
    LaunchedEffect(typing) {
        if (!onTv || !typing) return@LaunchedEffect
        withFrameNanos { }
        keyboard?.show()
    }
    var focused by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, color = if (focused) AvpColors.PrimaryGlow else AvpColors.TextSecondary) },
        singleLine = true,
        readOnly = !typing,
        keyboardOptions = if (onTv) KeyboardOptions(imeAction = ImeAction.Done) else KeyboardOptions.Default,
        keyboardActions = if (onTv) KeyboardActions(onDone = { typing = false; keyboard?.hide() }) else KeyboardActions.Default,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        colors = avpOutlinedTextFieldColors(),
        modifier = modifier
            .onFocusChanged { focused = it.isFocused; if (onTv && !it.isFocused) { typing = false; pressed = false } }
            .onPreviewKeyEvent { event ->
                // An open keyboard keeps these keys to itself, so while typing they mean that it was closed.
                if (!onTv) return@onPreviewKeyEvent false
                val down = event.type == KeyEventType.KeyDown
                when (event.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (down) pressed = true else if (pressed) {
                            pressed = false
                            if (typing) keyboard?.show() else typing = true
                        }
                        true
                    }
                    Key.DirectionUp -> down && focus.moveFocus(FocusDirection.Up)
                    Key.DirectionDown -> down && focus.moveFocus(FocusDirection.Down)
                    Key.DirectionLeft -> down && focus.moveFocus(FocusDirection.Left)
                    Key.DirectionRight -> down && focus.moveFocus(FocusDirection.Right)
                    else -> false
                }
            }
    )
}

@Composable
fun avpOutlinedTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = AvpColors.TextPrimary,
    unfocusedTextColor = AvpColors.TextPrimary,
    focusedBorderColor = AvpColors.Primary,
    unfocusedBorderColor = AvpColors.Divider,
    focusedLabelColor = AvpColors.PrimaryGlow,
    unfocusedLabelColor = AvpColors.TextSecondary,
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
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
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
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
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
            val retryFocus = remember { FocusRequester() }
            val keepFocus = LocalKeepFocus.current
            LaunchedEffect(Unit) { if (!keepFocus()) runCatching { retryFocus.requestFocus() } }
            Box(Modifier.focusRequester(retryFocus).focusGroup()) {
                AvpTextPill(icon = Icons.Rounded.Refresh, label = str(R.string.action_retry), onClick = onRetry)
            }
        }
    }
}
