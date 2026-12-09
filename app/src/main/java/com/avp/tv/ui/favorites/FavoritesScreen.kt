package com.avp.tv.ui.favorites

import com.avp.tv.i18n.str
import com.avp.tv.R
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.avp.tv.ui.theme.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.db.FavoriteEntity
import com.avp.tv.ui.theme.AvpColors

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FavoritesScreen(
    favorites: List<FavoriteEntity>,
    onOpenFavorite: (FavoriteEntity) -> Unit,
    onRenameFavorite: (FavoriteEntity, String) -> Unit,
    onRemoveFavorite: (Long) -> Unit
) {
    var renamingFav by remember { mutableStateOf<FavoriteEntity?>(null) }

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
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = AvpColors.FavoriteGold.copy(alpha = 0.7f),
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = str(R.string.no_favorites),
                        style = MaterialTheme.typography.titleLarge,
                        color = AvpColors.TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = str(R.string.no_favorites_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AvpColors.TextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 36.dp)
            ) {
                items(favorites, key = { it.id }) { fav ->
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

                        Surface(
                            onClick = { renamingFav = fav },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = AvpColors.Surface,
                                focusedContainerColor = AvpColors.Primary,
                                contentColor = AvpColors.TextSecondary,
                                focusedContentColor = Color.White
                            ),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Edit, contentDescription = str(R.string.action_rename), modifier = Modifier.size(20.dp))
                            }
                        }

                        Surface(
                            onClick = { onRemoveFavorite(fav.id) },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = AvpColors.Surface,
                                focusedContainerColor = AvpColors.Danger,
                                contentColor = AvpColors.Danger,
                                focusedContentColor = Color.White
                            ),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Delete, contentDescription = str(R.string.action_remove), modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    renamingFav?.let { fav ->
        var text by remember(fav.id) { mutableStateOf(fav.alias) }
        Dialog(onDismissRequest = { renamingFav = null }) {
            Column(
                modifier = Modifier
                    .width(440.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(AvpColors.SurfaceElevated)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(str(R.string.rename_favorite), style = MaterialTheme.typography.titleLarge, color = AvpColors.TextPrimary)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AvpColors.Primary,
                        unfocusedBorderColor = AvpColors.Divider,
                        focusedTextColor = AvpColors.TextPrimary,
                        unfocusedTextColor = AvpColors.TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Surface(
                        onClick = { renamingFav = null },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = AvpColors.Surface,
                            focusedContainerColor = AvpColors.Primary,
                            contentColor = AvpColors.TextPrimary,
                            focusedContentColor = Color.White
                        )
                    ) {
                        Text(str(R.string.action_cancel), modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        onClick = {
                            onRenameFavorite(fav, text)
                            renamingFav = null
                        },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = AvpColors.Primary,
                            focusedContainerColor = AvpColors.PrimaryGlow,
                            contentColor = Color(0xFF061124),
                            focusedContentColor = Color.White
                        )
                    ) {
                        Text(str(R.string.action_save), modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
                    }
                }
            }
        }
    }
}
