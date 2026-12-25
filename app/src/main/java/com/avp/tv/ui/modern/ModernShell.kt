package com.avp.tv.ui.modern

import com.avp.tv.data.prefs.AppSettings
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*
import com.avp.tv.R
import com.avp.tv.i18n.str
import com.avp.tv.ui.NavSection
import com.avp.tv.ui.components.AvpIconPill
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface
import kotlinx.coroutines.delay

internal enum class TopTab(@param:StringRes val labelRes: Int) {
    HOME(R.string.nav_home),
    LIVE(R.string.nav_live_tv),
    LIBRARY(R.string.nav_library),
    SEARCH(R.string.nav_search),
    SETTINGS(R.string.nav_settings),
    HELP(R.string.nav_help);

    /** Stored beside the hidden entries of the classic menu, which has its own switches. */
    val hiddenKey get() = "TOP_$name"

    /** Settings is where a hidden entry is brought back, and Help says so. */
    val canHide get() = this != SETTINGS && this != HELP

    fun isShown(hidden: Set<String>) = !canHide || hiddenKey !in hidden
}

/** Where the app opens and where Back ends up: the first entry that is not hidden. */
internal fun startTab(hidden: Set<String>) = TopTab.entries.first { it.isShown(hidden) }

internal fun topTab(section: NavSection, browsing: Boolean, searching: Boolean, helping: Boolean = false): TopTab = when {
    // Help lies over the open page, which is still there after Back.
    helping -> TopTab.HELP
    browsing -> TopTab.LIBRARY
    searching -> TopTab.SEARCH
    section == NavSection.HOME -> TopTab.HOME
    section == NavSection.IPTV -> TopTab.LIVE
    section == NavSection.SETTINGS -> TopTab.SETTINGS
    else -> TopTab.LIBRARY
}

/** The new layout: the menu along the top, and the current page below it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ModernShell(
    selected: TopTab,
    hidden: Set<String>,
    pageKey: String,
    pipTitle: String?,
    onSelect: (TopTab) -> Unit,
    onExpandPip: () -> Unit,
    onClosePip: () -> Unit,
    /** A line about the open page, in the empty part of the menu. The flag asks for a short one. */
    /** Set where highlighted channels are previewed. */
    previews: AppSettings? = null,
    note: @Composable (Modifier, Boolean) -> Unit = { modifier, _ -> Spacer(modifier) },
    page: @Composable () -> Unit
) {
    val tabFocus = remember { FocusRequester() }
    val pageFocus = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    // Something must always be highlighted, also after the highlighted item was removed.
    LaunchedEffect(hasFocus, pageKey) {
        if (hasFocus) return@LaunchedEffect
        delay(600)
        runCatching { pageFocus.requestFocus() }
        delay(150)
        runCatching { tabFocus.requestFocus() }
    }
    val preview = remember(previews == null) { if (previews == null) null else PreviewTarget() }
    CompositionLocalProvider(LocalPreviewTarget provides preview) { BoxWithConstraints(Modifier.fillMaxSize().onFocusChanged { hasFocus = it.hasFocus }) {
        val narrow = maxWidth < 600.dp
        Column {
            @Suppress("DEPRECATION")
            Row(
                Modifier.fillMaxWidth()
                    // Coming up from the page always lands on the open tab, not on the nearest one.
                    .focusProperties { enter = { if (it == FocusDirection.Up) tabFocus else FocusRequester.Default } }
                    .focusGroup()
                    .then(if (narrow) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                    .padding(horizontal = if (narrow) 10.dp else 28.dp).padding(top = 14.dp, bottom = 6.dp),
                Arrangement.spacedBy(6.dp), Alignment.CenterVertically
            ) {
                // A favorite folder opens in Library even when that entry is hidden.
                val focusTab = if (selected.isShown(hidden)) selected else startTab(hidden)

                @Composable
                fun tab(tab: TopTab, icon: ImageVector, iconOnly: Boolean = false) {
                    if (!tab.isShown(hidden)) return
                    TabButton(
                        icon, str(tab.labelRes), tab == selected, iconOnly,
                        if (tab == focusTab) Modifier.focusRequester(tabFocus) else Modifier
                    ) { onSelect(tab) }
                }

                tab(TopTab.HOME, Icons.Rounded.Home)
                tab(TopTab.LIVE, Icons.Rounded.LiveTv)
                tab(TopTab.LIBRARY, Icons.Rounded.VideoLibrary)
                if (!narrow) note(Modifier.weight(1f).padding(horizontal = 14.dp), pipTitle != null)
                if (pipTitle != null) {
                    TabButton(Icons.Rounded.OpenInFull, pipTitle, false, narrow, Modifier.widthIn(max = 210.dp), onExpandPip)
                    AvpIconPill(Icons.Rounded.Close, str(R.string.action_close), onClick = onClosePip)
                }
                tab(TopTab.SEARCH, Icons.Rounded.Search, narrow)
                tab(TopTab.SETTINGS, Icons.Rounded.Settings, narrow)
                tab(TopTab.HELP, Icons.AutoMirrored.Rounded.HelpOutline, iconOnly = true)
            }
            if (narrow) note(Modifier.padding(horizontal = 24.dp), false)
            Box(Modifier.weight(1f).fillMaxWidth().focusRequester(pageFocus).focusGroup()) { page() }
        }
        // One video at a time: the small player already uses the corner and the decoder.
        if (preview != null && previews != null && pipTitle == null) ChannelPreview(preview, previews)
    } }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TabButton(
    icon: ImageVector, label: String, selected: Boolean, iconOnly: Boolean, modifier: Modifier, onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick, modifier = modifier, shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) AvpColors.SurfaceElevated else Color.Transparent,
            focusedContainerColor = AvpColors.Primary,
            contentColor = if (selected) Color.White else AvpColors.TextSecondary, focusedContentColor = Color.White),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = shape))
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(icon, if (iconOnly) label else null, Modifier.size(20.dp))
            if (!iconOnly) Text(label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
