package com.avp.tv.ui.browser

import androidx.compose.material.icons.rounded.MoreHoriz
import com.avp.tv.data.model.cleanTitle
import com.avp.tv.ui.theme.LocalModernUi
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.db.WatchHistoryEntity
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpContextDialog
import com.avp.tv.ui.components.AvpDialogActionRow
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun FileListRow(
    item: NetworkFileItem,
    isFavorite: Boolean,
    history: WatchHistoryEntity?,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.014f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AvpColors.Surface.copy(alpha = 0.88f),
            focusedContainerColor = AvpColors.SurfaceFocused,
            contentColor = AvpColors.TextPrimary,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, AvpColors.PrimaryGlow))
        ),
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { if (it.isFocused) onFocused() }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (item.isDirectory) AvpColors.Primary.copy(alpha = 0.16f)
                            else AvpColors.Secondary.copy(alpha = 0.14f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (item.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = if (item.isDirectory) AvpColors.Primary else AvpColors.Secondary,
                        modifier = Modifier.size(22.dp)
                    )
                    CoverArt(item.fullUri, Modifier.fillMaxSize())
                }

                Spacer(Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (LocalModernUi.current) cleanTitle(item.name) else item.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (history != null && !history.isWatched() && history.positionMs > 5_000L && history.durationMs > 0L) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = str(R.string.resume_at, FileFormatUtils.formatDuration(history.positionMs), FileFormatUtils.formatDuration(history.durationMs)),
                            style = MaterialTheme.typography.labelMedium,
                            color = AvpColors.Secondary
                        )
                    }
                }

                // Subtle quality/format pills parsed from filename (purely visual)
                if (item.qualityBadges.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(end = 10.dp)
                    ) {
                        item.qualityBadges.forEach { badge ->
                            val isHighlight = badge == "4K" || badge == "HDR"
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(
                                        if (isHighlight) AvpColors.Primary.copy(alpha = 0.22f)
                                        else AvpColors.Background.copy(alpha = 0.55f)
                                    )
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = badge,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isHighlight) AvpColors.PrimaryGlow else AvpColors.TextSecondary
                                )
                            }
                        }
                    }
                }

                if (isFavorite) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = str(R.string.cd_favorite),
                        tint = AvpColors.FavoriteGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                }

                if (history.isWatched()) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x2E22C55E))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = str(R.string.watched),
                            tint = AvpColors.Watched,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = str(R.string.watched),
                            style = MaterialTheme.typography.labelSmall,
                            color = AvpColors.Watched
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                }

                if (item.formattedSize.isNotEmpty()) {
                    Text(
                        text = item.formattedSize,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AvpColors.TextSecondary
                    )
                    Spacer(Modifier.width(12.dp))
                }

                if (!LocalModernUi.current) Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(AvpColors.Background.copy(alpha = 0.65f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = item.extensionLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = AvpColors.TextSecondary
                    )
                }
            }

            if (history != null && !history.isWatched() && history.progressFraction > 0.01f) {
                LinearProgressIndicator(
                    progress = { history.progressFraction },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = AvpColors.Primary,
                    trackColor = AvpColors.Divider
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun FileGridCard(
    item: NetworkFileItem,
    isFavorite: Boolean,
    history: WatchHistoryEntity?,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AvpColors.Surface.copy(alpha = 0.88f),
            focusedContainerColor = AvpColors.SurfaceFocused,
            contentColor = AvpColors.TextPrimary
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, AvpColors.PrimaryGlow))
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(132.dp)
            .onFocusChanged { if (it.isFocused) onFocused() }
    ) {
        CoverArt(item.fullUri, Modifier.fillMaxSize().graphicsLayer { alpha = 0.38f })
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (item.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = if (item.isDirectory) AvpColors.Primary else AvpColors.Secondary,
                    modifier = Modifier.size(30.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    item.qualityBadges.firstOrNull()?.let { badge ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(AvpColors.Primary.copy(alpha = 0.2f))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(badge, style = MaterialTheme.typography.labelMedium, color = AvpColors.PrimaryGlow)
                        }
                    }
                    if (isFavorite) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = AvpColors.FavoriteGold,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (history.isWatched()) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = AvpColors.Secondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Column {
                Text(
                    text = if (LocalModernUi.current) cleanTitle(item.name) else item.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.formattedSize.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.formattedSize,
                        style = MaterialTheme.typography.labelMedium,
                        color = AvpColors.TextSecondary
                    )
                }
                if (history != null && !history.isWatched() && history.progressFraction > 0.01f) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { history.progressFraction },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                        color = AvpColors.Primary,
                        trackColor = AvpColors.Divider
                    )
                }
            }
        }
    }
}

@Composable
internal fun ShimmerLoadingList() {
    val infiniteTransition = rememberInfiniteTransition(label = "shimmer")
    val alphaState = infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmerAlpha"
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 4.dp, end = 12.dp)
            .graphicsLayer { alpha = alphaState.value }
    ) {
        repeat(8) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AvpColors.Surface)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AvpColors.SurfaceElevated)
                )
                Spacer(Modifier.width(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (it % 2 == 0) 0.55f else 0.42f)
                        .height(16.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(AvpColors.SurfaceElevated)
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ItemContextDialog(
    item: NetworkFileItem,
    isFavorite: Boolean,
    isWatched: Boolean,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayFromBeginning: () -> Unit,
    onToggleWatched: () -> Unit,
    onRequestDelete: () -> Unit,
    onFolderOptions: (() -> Unit)? = null
) {
    val modern = LocalModernUi.current
    AvpContextDialog(title = if (modern) cleanTitle(item.name) else item.name, scrollActions = true, onDismiss = onDismiss) { firstItemFocus ->
        AvpDialogActionRow(
            icon = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            label = if (isFavorite) str(R.string.remove_from_favorites) else str(if (modern) R.string.add_to_favorites else R.string.pin_to_favorites),
            modifier = Modifier.focusRequester(firstItemFocus),
            onClick = onToggleFavorite
        )

        if (!item.isDirectory) {
            AvpDialogActionRow(
                icon = Icons.Rounded.PlayArrow,
                label = str(R.string.play_from_beginning),
                onClick = onPlayFromBeginning
            )
            AvpDialogActionRow(
                icon = Icons.Rounded.CheckCircle,
                label = if (isWatched) str(R.string.mark_unwatched) else str(R.string.mark_watched),
                onClick = onToggleWatched
            )
        }

        ArtworkActions(item.fullUri, onDismiss)

        // For remotes without a Menu button: no need to scroll back up to the folder's own button.
        if (onFolderOptions != null) AvpDialogActionRow(Icons.Rounded.MoreHoriz, str(R.string.folder_options), onClick = onFolderOptions)

        AvpDialogActionRow(
            icon = Icons.Rounded.DeleteForever,
            label = if (item.isDirectory) str(R.string.delete_folder) else str(R.string.delete_file),
            danger = true,
            onClick = onRequestDelete
        )
    }
}
