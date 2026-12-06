package com.avp.tv.player

import android.view.KeyEvent
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.ui.PlaybackSession
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.delay

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ExoIptvPlayerScreen(
    session: PlaybackSession,
    settings: AppSettings,
    onPlayNext: () -> Boolean,
    onPlayPrevious: () -> Boolean,
    onFallbackToVlc: () -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val controller = remember { ExoIptvController(context, settings) }
    val uiState by controller.uiState.collectAsState()

    var showControls by remember { mutableStateOf(true) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var fillScreen by remember { mutableStateOf(false) }
    var consumedBackDown by remember { mutableStateOf(false) }
    var consumedCenterDown by remember { mutableStateOf(false) }

    val rootFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }

    LaunchedEffect(session.currentItem.fullUri) {
        controller.playUrl(session.currentItem.fullUri)
        lastInteractionMs = System.currentTimeMillis()
        showControls = true
    }

    LaunchedEffect(uiState.qualityNotice) {
        if (uiState.qualityNotice != null) {
            delay(3200)
            controller.clearQualityNotice()
        }
    }

    LaunchedEffect(uiState.shouldFallbackToVlc) {
        if (uiState.shouldFallbackToVlc) {
            onFallbackToVlc()
        }
    }

    LaunchedEffect(showControls, lastInteractionMs, uiState.isPlaying, showQualityDialog) {
        if (showControls && uiState.isPlaying && !showQualityDialog) {
            delay(4500)
            if (System.currentTimeMillis() - lastInteractionMs >= 4400 && !showQualityDialog) {
                showControls = false
            }
        }
    }

    LaunchedEffect(showControls) {
        if (showControls) {
            runCatching { playPauseFocus.requestFocus() }
        } else {
            runCatching { rootFocus.requestFocus() }
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    BackHandler {
        when {
            showQualityDialog -> showQualityDialog = false
            showControls -> showControls = false
            else -> onExit()
        }
    }

    val videoAr = if (uiState.videoWidth > 0 && uiState.videoHeight > 0) {
        (uiState.videoWidth.toFloat() / uiState.videoHeight.toFloat()).coerceIn(0.5f, 3.0f)
    } else {
        16f / 9f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                val code = native.keyCode

                if (showQualityDialog) {
                    return@onPreviewKeyEvent false
                }

                if (code == KeyEvent.KEYCODE_BACK) {
                    if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0 && showControls) {
                        consumedBackDown = true
                        showControls = false
                        return@onPreviewKeyEvent true
                    } else if (native.action == KeyEvent.ACTION_UP && consumedBackDown) {
                        consumedBackDown = false
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }

                if (native.action == KeyEvent.ACTION_UP) {
                    if (consumedCenterDown && (
                        code == KeyEvent.KEYCODE_DPAD_CENTER ||
                        code == KeyEvent.KEYCODE_ENTER ||
                        code == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                        code == KeyEvent.KEYCODE_BUTTON_A ||
                        code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    )) {
                        consumedCenterDown = false
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }

                if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false

                when (code) {
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER,
                    KeyEvent.KEYCODE_BUTTON_A,
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (!showControls && native.repeatCount == 0) {
                            consumedCenterDown = true
                            controller.togglePlayPause()
                            lastInteractionMs = System.currentTimeMillis()
                            showControls = true
                            true
                        } else {
                            lastInteractionMs = System.currentTimeMillis()
                            false
                        }
                    }

                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (!showControls) {
                            lastInteractionMs = System.currentTimeMillis()
                            showControls = true
                            true
                        } else {
                            lastInteractionMs = System.currentTimeMillis()
                            false
                        }
                    }

                    else -> false
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val surfaceModifier = if (fillScreen) {
            Modifier.fillMaxSize()
        } else {
            Modifier
                .fillMaxSize()
                .aspectRatio(videoAr, matchHeightConstraintsFirst = false)
        }

        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    keepScreenOn = true
                    controller.attachSurfaceView(this)
                }
            },
            onRelease = { view ->
                controller.detachSurfaceView(view)
            },
            modifier = surfaceModifier
        )

        if (uiState.isBuffering && uiState.errorMessage == null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = AvpColors.Primary, strokeWidth = 3.5.dp)
                if (uiState.isReconnecting) {
                    Spacer(Modifier.height(10.dp))
                    Text("Reconnecting stream...", style = MaterialTheme.typography.labelLarge, color = Color.White)
                }
            }
        }

        uiState.errorMessage?.let { err ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.78f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(err, style = MaterialTheme.typography.titleLarge, color = AvpColors.Danger)
                    Spacer(Modifier.height(16.dp))
                    ExoHudPill(icon = Icons.Rounded.PlayArrow, label = "Back to Channels", onClick = onExit)
                }
            }
        }

        // Subtle toast banner when quality is lowered automatically or manually
        AnimatedVisibility(
            visible = uiState.qualityNotice != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 74.dp, end = 36.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(AvpColors.SurfaceElevated.copy(alpha = 0.92f))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = uiState.qualityNotice ?: "",
                    style = MaterialTheme.typography.labelLarge,
                    color = AvpColors.Secondary
                )
            }
        }

        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.86f), Color.Black.copy(alpha = 0.4f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 36.dp, vertical = 24.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = session.currentItem.name,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${session.parentPath}  •  Channel ${session.currentIndex + 1} of ${session.playlist.size}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AvpColors.TextSecondary
                        )
                    }
                    Text("LIVE  •  HLS", style = MaterialTheme.typography.labelLarge, color = AvpColors.Secondary)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.92f))
                            )
                        )
                        .padding(horizontal = 36.dp, vertical = 26.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (session.playlist.size > 1) {
                            ExoHudIconBtn(Icons.Rounded.SkipPrevious, "Previous Channel") {
                                lastInteractionMs = System.currentTimeMillis()
                                onPlayPrevious()
                            }
                        }
                        ExoHudIconBtn(
                            icon = if (uiState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play/Pause",
                            primary = true,
                            modifier = Modifier.focusRequester(playPauseFocus)
                        ) {
                            lastInteractionMs = System.currentTimeMillis()
                            controller.togglePlayPause()
                        }
                        if (session.playlist.size > 1) {
                            ExoHudIconBtn(Icons.Rounded.SkipNext, "Next Channel") {
                                lastInteractionMs = System.currentTimeMillis()
                                onPlayNext()
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ExoHudPill(
                            icon = Icons.Rounded.HighQuality,
                            label = "Quality: ${uiState.activeQualityLabel}",
                            onClick = {
                                lastInteractionMs = System.currentTimeMillis()
                                showQualityDialog = true
                            }
                        )
                        ExoHudPill(
                            icon = Icons.Rounded.SwapHoriz,
                            label = "VLC Engine",
                            onClick = { onFallbackToVlc() }
                        )
                        ExoHudPill(
                            icon = Icons.Rounded.AspectRatio,
                            label = if (fillScreen) "Fill" else "Best Fit",
                            onClick = {
                                lastInteractionMs = System.currentTimeMillis()
                                fillScreen = !fillScreen
                            }
                        )
                    }
                }
            }
        }
    }

    if (showQualityDialog) {
        QualityPickerDialog(
            options = uiState.qualityOptions,
            selectedId = uiState.selectedQualityId,
            onSelect = { id ->
                controller.selectQuality(id)
                showQualityDialog = false
                lastInteractionMs = System.currentTimeMillis()
            },
            onDismiss = { showQualityDialog = false }
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun QualityPickerDialog(
    options: List<VideoQualityOption>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(440.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Stream Quality & Bitrate", style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary)
            Text(
                text = if (options.size <= 1) {
                    "This broadcast only offers a single fixed quality stream."
                } else {
                    "Pick a lower resolution/bitrate to eliminate buffering, or Auto for smart step-down."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = AvpColors.TextSecondary
            )

            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item(key = "AUTO") {
                    val isSelected = selectedId == "AUTO"
                    Surface(
                        onClick = { onSelect("AUTO") },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (isSelected) AvpColors.Primary.copy(alpha = 0.25f) else AvpColors.Surface,
                            focusedContainerColor = AvpColors.Primary,
                            contentColor = AvpColors.TextPrimary,
                            focusedContentColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth().focusRequester(firstFocus)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Auto (Smart Step-Down)", style = MaterialTheme.typography.titleMedium)
                            if (isSelected) {
                                Text("ACTIVE", style = MaterialTheme.typography.labelMedium, color = AvpColors.Secondary)
                            }
                        }
                    }
                }

                items(options, key = { it.id }) { opt ->
                    val isSelected = opt.id == selectedId
                    Surface(
                        onClick = { onSelect(opt.id) },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (isSelected) AvpColors.Primary.copy(alpha = 0.25f) else AvpColors.Surface,
                            focusedContainerColor = AvpColors.Primary,
                            contentColor = AvpColors.TextPrimary,
                            focusedContentColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(opt.label, style = MaterialTheme.typography.titleMedium)
                            if (isSelected) {
                                Text("ACTIVE", style = MaterialTheme.typography.labelMedium, color = AvpColors.Secondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ExoHudIconBtn(
    icon: ImageVector,
    contentDescription: String,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.12f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) AvpColors.Primary else Color.White.copy(alpha = 0.16f),
            focusedContainerColor = if (primary) AvpColors.PrimaryGlow else AvpColors.Primary,
            contentColor = if (primary) Color(0xFF061124) else Color.White,
            focusedContentColor = Color.White
        ),
        modifier = modifier.size(if (primary) 52.dp else 44.dp)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(if (primary) 28.dp else 22.dp))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ExoHudPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.14f),
            focusedContainerColor = AvpColors.Primary,
            contentColor = Color.White,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(1.5.dp, Color.White.copy(alpha = 0.7f)))
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}
