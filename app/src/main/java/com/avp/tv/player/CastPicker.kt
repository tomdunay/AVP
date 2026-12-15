package com.avp.tv.player

import com.avp.tv.i18n.str
import com.avp.tv.R
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.avp.tv.ui.theme.Surface
import androidx.tv.material3.Text
import com.avp.tv.ui.components.AvpDialogContainer
import com.avp.tv.ui.theme.AvpColors

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun CastDeviceRow(
    icon: ImageVector,
    label: String,
    isSelected: Boolean,
    selectedBg: Color,
    checkDesc: String,
    iconTint: Color = Color.White,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isSelected) selectedBg else AvpColors.Surface,
            focusedContainerColor = AvpColors.Primary,
            contentColor = Color.White
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = checkDesc,
                    tint = AvpColors.Secondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun CastPickerDialog(
    devices: List<CastDeviceOption>,
    activeDeviceName: String?,
    isScanning: Boolean,
    onSelectDevice: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    AvpDialogContainer(
        width = 440.dp,
        verticalSpacing = 10.dp,
        border = BorderStroke(1.dp, AvpColors.Divider),
        onDismiss = onDismiss
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(imageVector = Icons.Rounded.Cast, contentDescription = null, tint = AvpColors.Secondary, modifier = Modifier.size(22.dp))
                Text(text = str(R.string.cast_to_device), style = MaterialTheme.typography.headlineSmall, color = AvpColors.TextPrimary)
            }
            if (isScanning) {
                CircularProgressIndicator(color = AvpColors.Primary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            }
        }

        CastDeviceRow(
            icon = Icons.Rounded.Tv,
            label = str(R.string.this_device_local),
            isSelected = activeDeviceName == null,
            selectedBg = AvpColors.Primary.copy(alpha = 0.22f),
            checkDesc = str(R.string.cd_selected),
            onClick = { onSelectDevice(null) }
        )

        if (devices.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isScanning) str(R.string.searching_chromecast) else str(R.string.no_chromecast_found),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AvpColors.TextSecondary
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                items(devices, key = { it.id }) { dev ->
                    val isSelected = activeDeviceName == dev.name
                    CastDeviceRow(
                        icon = if (isSelected) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                        label = dev.name,
                        isSelected = isSelected,
                        selectedBg = AvpColors.Secondary.copy(alpha = 0.25f),
                        checkDesc = str(R.string.cd_connected),
                        iconTint = if (isSelected) AvpColors.Secondary else Color.White,
                        onClick = { onSelectDevice(dev.id) }
                    )
                }
            }
        }
    }
}
