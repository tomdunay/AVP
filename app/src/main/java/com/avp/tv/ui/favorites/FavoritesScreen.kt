package com.avp.tv.ui.favorites

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpConfirmDialog
import com.avp.tv.ui.components.AvpDialogButton
import com.avp.tv.ui.components.AvpDialogContainer
import com.avp.tv.ui.components.AvpEmptyStateCard
import com.avp.tv.ui.components.AvpRowIconButton
import com.avp.tv.ui.components.avpOutlinedTextFieldColors
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FavoritesScreen(
    favorites: List<FavoriteEntity>,
    onOpenFavorite: (FavoriteEntity) -> Unit,
    onRenameFavorite: (FavoriteEntity, String) -> Unit,
    onMoveFavorite: (Long, Int) -> Unit,
    onRemoveFavorite: (Long) -> Unit
) {
    var renamingFav by remember { mutableStateOf<FavoriteEntity?>(null) }
    var pendingRemoveFav by remember { mutableStateOf<FavoriteEntity?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(horizontal = 32.dp, vertical = 24.dp)
    ) {
        Text(
            text = str(R.string.favorites_title),
            style = MaterialTheme.typography.displaySmall,
            color = AvpColors.TextPrimary
        )
        Text(
            text = str(R.string.favorites_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = AvpColors.TextSecondary
        )
        Spacer(Modifier.height(20.dp))

        if (favorites.isEmpty()) {
            AvpEmptyStateCard(
                icon = Icons.Rounded.Star,
                iconTint = AvpColors.FavoriteGold.copy(alpha = 0.7f),
                title = str(R.string.no_favorites),
                subtitle = str(R.string.no_favorites_hint)
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 36.dp)
            ) {
                itemsIndexed(favorites, key = { _, fav -> fav.id }) { index, fav ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            onClick = { onOpenFavorite(fav) },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = AvpColors.Surface,
                                focusedContainerColor = AvpColors.SurfaceFocused,
                                contentColor = AvpColors.TextPrimary
                            ),
                            border = ClickableSurfaceDefaults.border(
                                focusedBorder = Border(BorderStroke(2.dp, AvpColors.FavoriteGold))
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(AvpColors.FavoriteGold.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (fav.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Movie,
                                        contentDescription = null,
                                        tint = AvpColors.FavoriteGold,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = fav.alias,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${fav.protocol}  •  /${fav.path.ifBlank { str(R.string.root_paren) }}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AvpColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        if (index > 0) AvpRowIconButton(
                            icon = Icons.Rounded.KeyboardArrowUp,
                            contentDescription = str(R.string.move_up),
                            onClick = { onMoveFavorite(fav.id, -1) }
                        )
                        if (index < favorites.lastIndex) AvpRowIconButton(
                            icon = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = str(R.string.move_down),
                            onClick = { onMoveFavorite(fav.id, 1) }
                        )
                        AvpRowIconButton(
                            icon = Icons.Rounded.Edit,
                            contentDescription = str(R.string.action_rename),
                            onClick = { renamingFav = fav }
                        )

                        AvpRowIconButton(
                            icon = Icons.Rounded.Delete,
                            contentDescription = str(R.string.action_remove),
                            tint = AvpColors.Danger,
                            focusedContainerColor = AvpColors.Danger,
                            onClick = { pendingRemoveFav = fav }
                        )
                    }
                }
            }
        }
    }

    renamingFav?.let { fav ->
        RenameFavoriteDialog(fav, { renamingFav = null }) { onRenameFavorite(fav, it) }
    }

    pendingRemoveFav?.let { fav ->
        AvpConfirmDialog(
            title = str(R.string.remove_favorite_confirm_title),
            message = str(R.string.remove_favorite_confirm_message, fav.alias),
            confirmLabel = str(R.string.action_remove),
            icon = Icons.Rounded.Star,
            onDismiss = { pendingRemoveFav = null },
            onConfirm = {
                pendingRemoveFav = null
                onRemoveFavorite(fav.id)
            }
        )
    }
}

@Composable
internal fun RenameFavoriteDialog(favorite: FavoriteEntity, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var text by remember(favorite.id) { mutableStateOf(favorite.alias) }
    AvpDialogContainer(width = 440.dp, verticalSpacing = 14.dp, onDismiss = onDismiss) {
        Text(str(R.string.rename_favorite), style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            colors = avpOutlinedTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            AvpDialogButton(label = str(R.string.action_cancel), onClick = onDismiss)
            Spacer(Modifier.width(10.dp))
            AvpDialogButton(
                label = str(R.string.action_save),
                primary = true,
                onClick = {
                    onRename(text)
                    onDismiss()
                }
            )
        }
    }
}
