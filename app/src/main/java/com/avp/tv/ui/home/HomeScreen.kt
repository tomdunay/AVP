package com.avp.tv.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.*
import com.avp.tv.R
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.i18n.str
import com.avp.tv.ui.MainViewModel
import com.avp.tv.ui.NavSection
import com.avp.tv.ui.browser.rememberVideoPicture
import com.avp.tv.ui.recent.HistoryActions
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun HomeScreen(model: MainViewModel) {
    val recent by model.watchHistory.collectAsStateWithLifecycle()
    val pinned by model.favorites.collectAsStateWithLifecycle()
    val locations by model.servers.collectAsStateWithLifecycle()
    var contextEntry by remember { mutableStateOf<WatchHistoryEntity?>(null) }
    HistoryActions(contextEntry, { contextEntry = null }, model::openFolderFromHistory,
        model::removeFromHistory, model::deleteFromHistory)
    val featured = featuredEntry(recent)
    val others = remember(recent, featured) { recent.filter { it.uri != featured?.uri } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text(str(R.string.nav_home), style = MaterialTheme.typography.displaySmall, color = AvpColors.TextPrimary)
        }
        if (featured != null) item { ResumeCard(featured, onLongClick = { contextEntry = featured }) { model.playFromHistory(featured) } }
        if (others.isNotEmpty()) item {
            Shelf(NavSection.RECENT.label) {
                items(others, key = { it.uri }) { entry ->
                    RecentTile(entry, onLongClick = { contextEntry = entry }) { model.playFromHistory(entry) }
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

/** The video's picture, darkened towards the bottom so text stays readable over it. */
@Composable
internal fun TilePicture(source: String, modifier: Modifier) {
    val picture = rememberVideoPicture(source) ?: return
    Image(remember(picture) { picture.asImageBitmap() }, null, modifier.drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(listOf(Color(0x80000000), Color(0xD9000000))))
    }, contentScale = ContentScale.Crop)
}

/** The video on the large card: the latest one stopped partway. */
internal fun featuredEntry(recent: List<WatchHistoryEntity>) =
    recent.firstOrNull { !it.completed && it.positionMs > 5000 }

@Composable
private fun Shelf(title: String, content: LazyListScope.() -> Unit) {
    Text(title, style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary)
    LazyRow(contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Tile(icon: ImageVector, name: String, detail: String, accent: Color, onLongClick: (() -> Unit)? = null, open: () -> Unit) {
    Surface(onClick = open, onLongClick = onLongClick, shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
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
internal fun RecentTile(entry: WatchHistoryEntity, onLongClick: (() -> Unit)? = null, open: () -> Unit) {
    val started = !entry.completed && entry.positionMs > 5000 && entry.durationMs > 0
    val length = when {
        entry.durationMs > 0 -> FileFormatUtils.formatDuration(entry.durationMs)
        entry.parentPath.isNotBlank() && !entry.parentPath.contains("://") -> "${str(R.string.badge_live)} · ${entry.parentPath}"
        else -> str(R.string.badge_live)
    }
    Surface(onClick = open, onLongClick = onLongClick, shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = AvpColors.SurfaceElevated,
            focusedContainerColor = AvpColors.SurfaceFocused)) {
        Box(Modifier.size(190.dp, 116.dp)) {
            TilePicture(entry.uri, Modifier.matchParentSize())
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Icon(when {
                    entry.completed -> Icons.Rounded.CheckCircle
                    entry.durationMs <= 0L -> Icons.Rounded.LiveTv
                    else -> Icons.Rounded.PlayCircleFilled
                }, null,
                    tint = AvpColors.Secondary)
                Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis, color = AvpColors.TextPrimary)
                Text(if (started) FileFormatUtils.formatDuration(entry.positionMs) + " / " + length else length,
                    style = MaterialTheme.typography.labelMedium, color = AvpColors.Secondary, maxLines = 1)
            }
            if (started) LinearProgressIndicator(
                progress = { entry.progressFraction },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                color = AvpColors.Secondary, trackColor = AvpColors.SurfaceFocused,
                gapSize = 0.dp, drawStopIndicator = {})
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ResumeCard(featured: WatchHistoryEntity, onLongClick: (() -> Unit)? = null, onResume: () -> Unit) {
    Surface(onClick = onResume, onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(20.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f)) {
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(
            listOf(Color(0xFF203D69), Color(0xFF103D44))))) {
            TilePicture(featured.uri, Modifier.matchParentSize())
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
                    LinearProgressIndicator(
                        progress = { featured.progressFraction }, modifier = Modifier.fillMaxWidth(),
                        color = AvpColors.Secondary, trackColor = AvpColors.SurfaceFocused)
                }
            }
        }
    }
}
