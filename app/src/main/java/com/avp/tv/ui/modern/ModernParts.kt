package com.avp.tv.ui.modern

import com.avp.tv.data.iptv.ChannelLogoCache
import androidx.compose.foundation.Image
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import kotlinx.coroutines.delay
import com.avp.tv.ui.theme.LocalKeepFocus
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*
import com.avp.tv.ui.browser.TilePicture
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface

/** Highlights one item when a page opens: the one used last, or the first. */
internal class StartFocus(private val page: String, private val memory: MutableMap<String, String>, val target: String?) {
    val requester = FocusRequester()
    var landed = false

    fun Modifier.tracked(key: String): Modifier =
        then(if (key == target) Modifier.focusRequester(requester) else Modifier).onFocusChanged {
            if (it.hasFocus) {
                memory[page] = key
                landed = true
            }
        }
}

@Composable
internal fun rememberStartFocus(page: String, memory: MutableMap<String, String>, keys: List<String>): StartFocus {
    val start = remember(page) { StartFocus(page, memory, memory[page]?.takeIf { it in keys } ?: keys.firstOrNull()) }
    val keepFocus = LocalKeepFocus.current
    LaunchedEffect(start) {
        // Lazy rows place their items a few frames after the page itself appears.
        repeat(30) {
            withFrameNanos { }
            if (start.landed || start.target == null || keepFocus()) return@LaunchedEffect
            runCatching { start.requester.requestFocus() }
        }
    }
    return start
}

/** When the highlighted item is removed, moves the highlight to the one that takes its place instead of losing it. */
@Composable
internal fun rememberRemovalFocus(page: String, memory: MutableMap<String, String>, keys: List<String>): (String) -> Modifier {
    val requester = remember(page) { FocusRequester() }
    var before by remember(page) { mutableStateOf(keys) }
    var next by remember(page) { mutableStateOf<String?>(null) }
    LaunchedEffect(page, keys) {
        val gone = before.indexOf(memory[page]).takeIf { it >= 0 && memory[page] !in keys }
        before = keys
        if (gone == null || keys.isEmpty()) return@LaunchedEffect
        next = keys[gone.coerceAtMost(keys.lastIndex)]
        withFrameNanos { }
        withFrameNanos { }
        runCatching { requester.requestFocus() }
    }
    return { key -> if (key == next) Modifier.focusRequester(requester) else Modifier }
}

internal data class TileItem(
    val key: String,
    val icon: ImageVector,
    val title: String,
    val detail: String = "",
    val accent: Color = AvpColors.PrimaryGlow,
    /** Address of the video whose picture fills the tile. */
    val picture: String? = null,
    val progress: Float = 0f,
    val wide: Boolean = false,
    /** Line along the top in the color of the channel's source. */
    val stripe: Color? = null,
    /** Address of the channel's logo, which takes the place of the icon. */
    val logo: String? = null,
    /** Live stream to preview while the tile is highlighted. */
    val preview: String? = null,
    val onHold: (() -> Unit)? = null,
    val onClick: () -> Unit
)

internal data class TileRow(val title: String, val items: List<TileItem>)

/** Titled rows of tiles, the shape shared by Home and Library. */
@Composable
internal fun TileRows(page: String, rows: List<TileRow>, memory: MutableMap<String, String>) {
    val shown = rows.filter { it.items.isNotEmpty() }
    val start = rememberStartFocus(page, memory, shown.flatMap { row -> row.items.map { it.key } })
    val afterRemoval = rememberRemovalFocus(page, memory, shown.flatMap { row -> row.items.map { it.key } })
    val startRow = remember(page) { shown.indexOfFirst { row -> row.items.any { it.key == start.target } }.coerceAtLeast(0) }
    LazyColumn(
        Modifier.fillMaxSize(), rememberLazyListState(startRow),
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(shown, key = { _, row -> row.title }) { _, row ->
            val keys = row.items.map { it.key }
            val state = rememberLazyListState(remember(page) { keys.indexOf(start.target).coerceAtLeast(0) })
            // Watching something moves it to the front; follow it so the highlight stays in view.
            LaunchedEffect(keys) {
                val focused = keys.indexOf(memory[page])
                if (focused >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == focused }) state.scrollToItem(focused)
            }
            Column {
                Text(row.title, Modifier.padding(horizontal = 32.dp), color = AvpColors.TextPrimary,
                    style = MaterialTheme.typography.titleLarge)
                LazyRow(state = state, contentPadding = PaddingValues(horizontal = 32.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(row.items, key = { _, item -> item.key }) { _, item ->
                        PageTile(item, with(start) { afterRemoval(item.key).tracked(item.key) }.width(if (item.wide) 320.dp else 190.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PageTile(item: TileItem, modifier: Modifier = Modifier) {
    Surface(
        onClick = item.onClick, onLongClick = item.onHold, modifier = modifier.height(116.dp).previewed(item.preview),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        colors = ClickableSurfaceDefaults.colors(containerColor = AvpColors.SurfaceElevated,
            focusedContainerColor = AvpColors.SurfaceFocused, contentColor = AvpColors.TextPrimary,
            focusedContentColor = Color.White),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, AvpColors.PrimaryGlow),
            shape = RoundedCornerShape(14.dp)))
    ) {
        Box(Modifier.fillMaxSize()) {
            val logo = rememberLogo(item.logo)
            if (logo != null && item.stripe != null) Box(Modifier.matchParentSize().background(
                Brush.verticalGradient(listOf(item.stripe.copy(alpha = 0.24f), Color.Transparent))))
            if (item.picture != null) TilePicture(item.picture, Modifier.matchParentSize())
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                if (logo != null) TileLogo(logo)
                else Icon(item.icon, null, Modifier.size(if (item.wide) 32.dp else 24.dp), tint = item.accent)
                Column {
                    Text(item.title, style = if (item.wide) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                        maxLines = if (item.wide || item.detail.isNotBlank()) 1 else 2, overflow = TextOverflow.Ellipsis)
                    if (item.detail.isNotBlank()) Text(item.detail, style = MaterialTheme.typography.bodyMedium,
                        color = AvpColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (item.stripe != null) Box(Modifier.fillMaxWidth().height(4.dp).background(item.stripe))
            if (item.progress > 0f) LinearProgressIndicator(
                progress = { item.progress }, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                color = AvpColors.Secondary, trackColor = AvpColors.SurfaceFocused, gapSize = 0.dp, drawStopIndicator = {})
        }
    }
}

@Composable
private fun rememberLogo(url: String?): ImageBitmap? {
    if (url == null) return null
    val context = LocalContext.current
    var logo by remember(url) { mutableStateOf(ChannelLogoCache.getFromMemory(url)) }
    LaunchedEffect(url) { if (logo == null) logo = ChannelLogoCache.load(context, url) }
    return logo
}

@Composable
private fun TileLogo(logo: ImageBitmap) {
    val plate = remember(logo) { if (isDarkLogo(logo)) Color(0xFFE8ECF4) else Color.Transparent }
    Image(logo, null, Modifier.height(42.dp).widthIn(max = 120.dp).clip(RoundedCornerShape(8.dp)).background(plate)
        .padding(if (plate == Color.Transparent) 0.dp else 4.dp),
        contentScale = ContentScale.Fit, alignment = Alignment.CenterStart, filterQuality = FilterQuality.Medium)
}

/** Dark lettering without a background of its own would vanish on a dark tile. */
private fun isDarkLogo(logo: ImageBitmap): Boolean {
    val bitmap = logo.asAndroidBitmap()
    val samples = ArrayList<Int>(256)
    for (x in 0 until 16) for (y in 0 until 16) {
        samples += runCatching { bitmap.getPixel(x * bitmap.width / 16, y * bitmap.height / 16) }.getOrNull() ?: return false
    }
    return isDarkArtwork(samples)
}

internal fun isDarkArtwork(pixels: List<Int>): Boolean {
    val solid = pixels.filter { (it ushr 24) > 128 }
    if (solid.isEmpty() || solid.size > pixels.size * 0.9) return false
    return solid.map { (it shr 16 and 255) * 0.3 + (it shr 8 and 255) * 0.59 + (it and 255) * 0.11 }.average() < 70
}

/** [needsOk] is for choices that open a dialog: those must not pop up while passing by. */
internal data class Chip(val key: String, val label: String, val needsOk: Boolean = false, val color: Color? = null, val onClick: () -> Unit)

/** Long enough to pass over a choice without opening it. */
private const val OPEN_DELAY_MS = 350L

/** A row of choices with one selected; scrolls sideways when it does not fit. Stopping on a choice opens it. */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun ChipBar(chips: List<Chip>, selected: String, modifier: Modifier = Modifier, onFocused: (Boolean) -> Unit = {}) {
    val state = rememberLazyListState()
    val selectedFocus = remember { FocusRequester() }
    var focused by remember { mutableStateOf<String?>(null) }
    var opened by remember { mutableStateOf<String?>(null) }
    fun shows(key: String) = state.layoutInfo.visibleItemsInfo.any { it.key == key }

    val current by rememberUpdatedState(chips)
    val currentSelected by rememberUpdatedState(selected)
    LaunchedEffect(focused) {
        val key = focused ?: return@LaunchedEffect
        delay(OPEN_DELAY_MS)
        val chip = current.find { it.key == key } ?: return@LaunchedEffect
        if (key != currentSelected && !chip.needsOk) {
            opened = key
            chip.onClick()
        }
    }
    LaunchedEffect(selected, focused == null) {
        if (!shows(selected)) state.scrollToItem(chips.indexOfFirst { it.key == selected }.coerceAtLeast(0))
        // Back can change the choice while the highlight is in this row: take it along.
        if (focused != null && focused != selected && opened != selected) {
            withFrameNanos { }
            runCatching { selectedFocus.requestFocus() }
        }
        opened = null
    }
    @Suppress("DEPRECATION")
    LazyRow(
        modifier.fillMaxWidth().onFocusChanged {
            onFocused(it.hasFocus)
            if (!it.hasFocus) focused = null
        }.focusProperties {
            // Passing through on the way up or down must not open whichever choice happens to be nearest.
            enter = { if (shows(currentSelected)) selectedFocus else FocusRequester.Default }
        }.focusGroup(),
        state, contentPadding = PaddingValues(horizontal = 32.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(chips, key = { _, chip -> chip.key }) { _, chip ->
            val on = chip.key == selected
            Surface(
                onClick = chip.onClick,
                modifier = (if (on) Modifier.focusRequester(selectedFocus) else Modifier)
                    .onFocusChanged { if (it.isFocused) focused = chip.key },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (on) AvpColors.SurfaceFocused else AvpColors.SurfaceElevated,
                    focusedContainerColor = AvpColors.Primary,
                    contentColor = if (on) Color.White else AvpColors.TextSecondary, focusedContentColor = Color.White),
                border = ClickableSurfaceDefaults.border(
                    border = if (on) Border(BorderStroke(1.5.dp, AvpColors.Secondary), shape = RoundedCornerShape(10.dp)) else Border.None,
                    focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = RoundedCornerShape(10.dp)))
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    if (chip.color != null) Box(Modifier.size(9.dp).background(chip.color, CircleShape).border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape))
                    Text(chip.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}
