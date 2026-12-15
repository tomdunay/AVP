package com.avp.tv.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.*
import com.avp.tv.ui.theme.Surface
import com.avp.tv.R
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.i18n.str
import com.avp.tv.ui.MainViewModel
import com.avp.tv.ui.browser.CoverArt
import androidx.compose.ui.graphics.graphicsLayer
import com.avp.tv.ui.iptv.ChannelSearch
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.ui.NavSection
import com.avp.tv.ui.components.AvpSearchBar
import com.avp.tv.ui.theme.AvpColors

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun HomeScreen(model: MainViewModel) {
    val history by model.watchHistory.collectAsStateWithLifecycle()
    val favorites by model.favorites.collectAsStateWithLifecycle()
    val servers by model.servers.collectAsStateWithLifecycle()
    val iptv by model.iptvState.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    val term = query.trim()
    val recent = history.filter { it.title.contains(term, true) }
    val pinned = favorites.filter { it.alias.contains(term, true) }
    val locations = servers.filter { it.name.contains(term, true) }
    val featured = recent.firstOrNull { !it.completed && it.positionMs > 5000 }
    val settings by model.settings.collectAsStateWithLifecycle()
    val index = remember(iptv.countries) { lazy { ChannelSearch(iptv.countries) } }
    var matches by remember(index, term, settings.hiddenIptvChannels) { mutableStateOf(emptyList<IptvChannel>()) }
    LaunchedEffect(index, term, settings.hiddenIptvChannels, favorites) {
        if (term.length >= 2) {
            kotlinx.coroutines.delay(150)
            matches = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                index.value.find(term, settings.hiddenIptvChannels, favorites.map { it.fullUri }.toSet())
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text(str(R.string.nav_home), style = MaterialTheme.typography.displaySmall)
            AvpSearchBar(true, query, str(R.string.cd_search)) { query = it }
        }
        if (featured != null) item { ResumeCard(featured) { model.playFromHistory(featured) } }
        if (matches.isNotEmpty()) item {
            Shelf(NavSection.IPTV.label) {
                itemsIndexed(matches) { i, ch ->
                    Tile(Icons.Rounded.LiveTv, ch.name, ch.category, AvpColors.Secondary) {
                        model.playIptvChannel(ch, matches, i)
                    }
                }
            }
        }
        if (recent.isNotEmpty()) item {
            Shelf(NavSection.RECENT.label) {
                items(recent, key = { it.uri }) { entry ->
                    Tile(if (entry.completed) Icons.Rounded.CheckCircle else Icons.Rounded.PlayCircleFilled,
                        entry.title, FileFormatUtils.formatDuration(entry.durationMs), AvpColors.Secondary) {
                        model.playFromHistory(entry)
                    }
                }
            }
        }
        if (pinned.isNotEmpty()) item {
            Shelf(NavSection.FAVORITES.label) {
                items(pinned, key = { it.id }) { fav ->
                    Tile(Icons.Rounded.Star, fav.alias, fav.protocol, AvpColors.FavoriteGold) { model.openFavorite(fav) }
                }
            }
        }
        item {
            Shelf(NavSection.NETWORK.label) {
                items(locations, key = { it.id }) { server ->
                    Tile(Icons.Rounded.Lan, server.name, server.protocol.name, AvpColors.PrimaryGlow) { model.openServer(server) }
                }
                item { Tile(Icons.Rounded.Lan, NavSection.NETWORK.label, "", AvpColors.PrimaryGlow) { model.selectSection(NavSection.NETWORK) } }
                item { Tile(Icons.Rounded.LiveTv, NavSection.IPTV.label, "", AvpColors.Secondary) { model.selectSection(NavSection.IPTV) } }
            }
        }
    }
}

@Composable
private fun Shelf(title: String, content: LazyListScope.() -> Unit) {
    Text(title, style = MaterialTheme.typography.titleLarge)
    LazyRow(contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Tile(icon: ImageVector, name: String, detail: String, accent: Color, open: () -> Unit) {
    Surface(onClick = open, shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = AvpColors.SurfaceElevated,
            focusedContainerColor = AvpColors.SurfaceFocused)) {
        Column(Modifier.size(190.dp, 116.dp).padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Icon(icon, null, tint = accent)
            Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, color = AvpColors.TextPrimary)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.labelMedium, color = accent)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ResumeCard(featured: com.avp.tv.data.db.WatchHistoryEntity, onResume: () -> Unit) {
    Surface(onClick = { onResume() },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(20.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f)) {
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(
            listOf(Color(0xFF203D69), Color(0xFF103D44))))) {
            CoverArt(featured.uri, Modifier.matchParentSize().graphicsLayer { alpha = 0.32f })
            Row(Modifier.fillMaxWidth().padding(24.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PlayCircleFilled, str(R.string.continue_watching),
                    Modifier.size(52.dp), tint = AvpColors.Secondary)
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(str(R.string.continue_watching), color = AvpColors.Secondary)
                    Text(featured.title, style = MaterialTheme.typography.headlineMedium,
                        color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(str(R.string.resume_at, FileFormatUtils.formatDuration(featured.positionMs),
                        FileFormatUtils.formatDuration(featured.durationMs)),
                        color = AvpColors.TextPrimary)
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { featured.progressFraction }, modifier = Modifier.fillMaxWidth(),
                        color = AvpColors.Secondary, trackColor = AvpColors.SurfaceFocused)
                }
            }
        }
    }
}
