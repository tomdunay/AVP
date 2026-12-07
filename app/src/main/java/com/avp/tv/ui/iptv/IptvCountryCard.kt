package com.avp.tv.ui.iptv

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.avp.tv.data.iptv.IptvCountryGroup
import com.avp.tv.ui.theme.AvpColors

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun CountryCard(
    group: IptvCountryGroup,
    isFavorite: Boolean,
    isPinnedToTop: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.035f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isPinnedToTop) AvpColors.SurfaceElevated.copy(alpha = 0.92f) else AvpColors.Surface.copy(alpha = 0.88f),
            focusedContainerColor = AvpColors.SurfaceFocused,
            contentColor = AvpColors.TextPrimary,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (isPinnedToTop) Border(BorderStroke(1.dp, AvpColors.Primary.copy(alpha = 0.45f))) else Border.None,
            focusedBorder = Border(BorderStroke(2.dp, AvpColors.PrimaryGlow))
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(94.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AvpColors.Primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = null,
                    tint = AvpColors.Primary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.country,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${group.channels.size} channel${if (group.channels.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = AvpColors.Secondary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isPinnedToTop) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = "Pinned to Top",
                        tint = AvpColors.PrimaryGlow,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (isFavorite) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = "Favorite Country",
                        tint = AvpColors.FavoriteGold,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
