package com.avp.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PlayCircleFilled
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.data.iptv.IptvSource
import com.avp.tv.i18n.str
import com.avp.tv.ui.NavSection
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.LocalHighContrast
import com.avp.tv.ui.theme.Surface

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun AvpNavRail(
    selected: NavSection,
    hiddenSections: Set<String>,
    isHidden: Boolean,
    pipTitle: String?,
    initialFocusRequester: FocusRequester? = null,
    onToggleHideRail: () -> Unit,
    onExpandPip: () -> Unit,
    onClosePip: () -> Unit,
    iptvSource: IptvSource = IptvSource.COUNTRIES,
    onChannelLists: () -> Unit,
    onSelectIptvSource: (IptvSource) -> Unit = {},
    onSelect: (NavSection) -> Unit
) {
    // IPTV is a drop-down: Countries plus one entry per FAST service
    var iptvExpanded by rememberSaveable { mutableStateOf(selected == NavSection.IPTV) }

    Column(
        modifier = Modifier
            .width(178.dp)
            .fillMaxHeight()
            .background(AvpColors.SurfaceGlass)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Brand Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayCircleFilled,
                contentDescription = null,
                tint = AvpColors.Primary,
                modifier = Modifier.size(30.dp)
            )
            Column {
                Text(
                    text = "AVP",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AvpColors.TextPrimary,
                    letterSpacing = 1.sp
                )
                Text(
                    text = str(R.string.app_tagline),
                    fontSize = 10.sp,
                    color = AvpColors.Secondary
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        val focusTarget = selected.visibleOrFallback(hiddenSections)
        val focusMod: (NavSection) -> Modifier = { section ->
            if (focusTarget == section && initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier
        }
        listOf(
            Triple(NavSection.HOME, Icons.Rounded.Home, AvpColors.PrimaryGlow),
            Triple(NavSection.FAVORITES, Icons.Rounded.Star, AvpColors.FavoriteGold),
            Triple(NavSection.NETWORK, Icons.Rounded.Lan, AvpColors.Primary),
            Triple(NavSection.RECENT, Icons.Rounded.History, AvpColors.Secondary)
        ).forEach { (section, icon, accent) ->
            if (!section.visibleInRail(hiddenSections)) return@forEach
            NavRailItem(
                icon = icon,
                label = section.label,
                selected = selected == section,
                accent = accent,
                modifier = focusMod(section),
                onClick = { onSelect(section) }
            )
        }
        if (NavSection.IPTV.visibleInRail(hiddenSections)) {
            NavRailItem(
                icon = Icons.Rounded.LiveTv,
                label = NavSection.IPTV.label,
                selected = selected == NavSection.IPTV,
                accent = AvpColors.PipAccent,
                modifier = focusMod(NavSection.IPTV),
                trailingIcon = if (iptvExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                onClick = {
                    if (selected != NavSection.IPTV) {
                        iptvExpanded = true
                        onSelect(NavSection.IPTV)
                    } else {
                        iptvExpanded = !iptvExpanded
                    }
                }
            )

            if (iptvExpanded) {
                Column(
                    modifier = Modifier
                        .padding(start = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    NavRailSubItem(
                        label = str(R.string.channel_lists),
                        selected = false,
                        accent = AvpColors.PipAccent,
                        onClick = onChannelLists
                    )
                    IptvSource.entries.forEach { source ->
                        NavRailSubItem(
                            label = if (source == IptvSource.COUNTRIES) str(R.string.iptv_source_countries) else source.label,
                            selected = selected == NavSection.IPTV && iptvSource == source,
                            accent = AvpColors.PipAccent,
                            onClick = { onSelectIptvSource(source) }
                        )
                    }
                }
            }
        }

        if (pipTitle != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AvpColors.Primary.copy(alpha = 0.16f))
                    .border(1.dp, AvpColors.Primary.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = str(R.string.now_playing),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = AvpColors.Secondary,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = pipTitle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    PipRailActionButton(
                        icon = Icons.Rounded.OpenInFull,
                        label = str(R.string.full_screen),
                        contentDescription = str(R.string.cd_expand),
                        primary = true,
                        onClick = onExpandPip
                    )
                    PipRailActionButton(
                        icon = Icons.Rounded.Close,
                        label = str(R.string.close_pip),
                        contentDescription = str(R.string.close_pip),
                        primary = false,
                        onClick = onClosePip
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        NavRailItem(
            icon = if (isHidden) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft,
            label = if (isHidden) str(R.string.action_unhide) else str(R.string.action_hide),
            selected = false,
            accent = AvpColors.Primary,
            onClick = onToggleHideRail
        )

        NavRailItem(
            icon = Icons.Rounded.Settings,
            label = NavSection.SETTINGS.label,
            selected = selected == NavSection.SETTINGS,
            accent = AvpColors.TextSecondary,
            modifier = focusMod(NavSection.SETTINGS),
            onClick = { onSelect(NavSection.SETTINGS) }
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PipRailActionButton(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    primary: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) AvpColors.Primary else AvpColors.SurfaceElevated,
            focusedContainerColor = if (primary) AvpColors.PrimaryGlow else AvpColors.Danger,
            contentColor = if (primary) Color.White else AvpColors.TextSecondary,
            focusedContentColor = Color.White
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = if (primary) 6.dp else 5.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(5.dp))
            Text(label, fontSize = 11.sp, fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun RailAction(selected: Boolean, modifier: Modifier, onClick: () -> Unit, body: @Composable () -> Unit) {
    // Change only the two affected rows on focus transfer. No scaling or full-rail alpha layer.
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val highContrast = LocalHighContrast.current
    val fill = when {
        focused -> AvpColors.SurfaceFocused
        selected -> AvpColors.SurfaceElevated
        else -> Color.Transparent
    }
    val outline = if (highContrast) Modifier.border(3.dp, Color.White, shape)
        else Modifier.border(2.dp, AvpColors.PrimaryGlow, shape)
    Box(modifier.fillMaxWidth().background(fill, shape)
        .then(if (focused) outline else Modifier)
        .onFocusChanged { focused = it.isFocused }
        .clickable(interactionSource = null, indication = null, onClick = onClick)) {
        CompositionLocalProvider(
            LocalContentColor provides if (selected || focused) Color.White else AvpColors.TextSecondary
        ) { body() }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun NavRailItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    trailingIcon: ImageVector? = null,
    onClick: () -> Unit
) {
    RailAction(selected, modifier, onClick) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(20.dp)
                    .clip(CircleShape)
                    .background(if (selected) accent else Color.Transparent)
            )
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) accent else AvpColors.TextSecondary,
                modifier = Modifier.size(21.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            if (trailingIcon != null) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = AvpColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** A compact entry under an expanded rail item (the IPTV sources). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun NavRailSubItem(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    RailAction(selected, Modifier, onClick) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (selected) accent else AvpColors.TextSecondary.copy(alpha = 0.35f))
            )
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
