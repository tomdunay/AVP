package com.avp.tv.ui.network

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import com.avp.tv.data.model.DiscoveredDevice
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.ui.theme.AvpColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun NetworkScreen(
    servers: List<NetworkServer>,
    discoveredDevices: List<DiscoveredDevice>,
    isScanning: Boolean,
    onOpenServer: (NetworkServer) -> Unit,
    onOpenDiscoveredDevice: (DiscoveredDevice) -> Unit,
    onSaveServer: (NetworkServer) -> Unit,
    onDeleteServer: (Long) -> Unit,
    onTestConnection: suspend (NetworkServer) -> Result<String>,
    onStartScan: () -> Unit,
    onPlayDirectUrl: (String, String) -> Unit
) {
    var editingServer by remember { mutableStateOf<NetworkServer?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showDirectUrlDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (discoveredDevices.isEmpty() && !isScanning) {
            onStartScan()
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(horizontal = 32.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 40.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = str(R.string.network_locations),
                        style = MaterialTheme.typography.displaySmall,
                        color = AvpColors.TextPrimary
                    )
                    Text(
                        text = str(R.string.network_locations_sub),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AvpColors.TextSecondary
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionPill(
                        icon = Icons.Rounded.Add,
                        label = str(R.string.add_server),
                        primary = true,
                        onClick = {
                            editingServer = null
                            showAddDialog = true
                        }
                    )
                    ActionPill(
                        icon = Icons.Rounded.Link,
                        label = str(R.string.direct_url),
                        onClick = { showDirectUrlDialog = true }
                    )
                    ActionPill(
                        icon = Icons.Rounded.Radar,
                        label = if (isScanning) str(R.string.scanning) else str(R.string.scan_lan),
                        onClick = onStartScan
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // --- Saved Servers ---
        item {
            Text(
                text = str(R.string.saved_servers),
                style = MaterialTheme.typography.labelLarge,
                color = AvpColors.TextMuted,
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
            )
        }

        if (servers.isEmpty()) {
            item(key = "no_saved_servers", contentType = "empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(AvpColors.Surface)
                        .padding(24.dp)
                ) {
                    Text(
                        text = str(R.string.no_saved_servers),
                        style = MaterialTheme.typography.bodyLarge,
                        color = AvpColors.TextSecondary
                    )
                }
            }
        } else {
            items(servers, key = { "srv_${it.id}" }, contentType = { "saved_server" }) { server ->
                SavedServerRow(
                    server = server,
                    onOpen = { onOpenServer(server) },
                    onEdit = {
                        editingServer = server
                        showAddDialog = true
                    },
                    onDelete = { onDeleteServer(server.id) }
                )
            }
        }

        // --- Discovered LAN Devices ---
        item(key = "lan_header", contentType = "section_header") {
            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(bottom = 4.dp)
            ) {
                Text(
                    text = str(R.string.local_network_discovered),
                    style = MaterialTheme.typography.labelLarge,
                    color = AvpColors.TextMuted
                )
                if (isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = AvpColors.Primary
                    )
                }
            }
        }

        if (discoveredDevices.isEmpty()) {
            item(key = "no_lan_devices", contentType = "empty") {
                Text(
                    text = if (isScanning) str(R.string.searching_lan)
                    else str(R.string.no_local_servers),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AvpColors.TextSecondary,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        } else {
            items(discoveredDevices, key = { "lan_${it.protocol}_${it.uri}" }, contentType = { "discovered_device" }) { dev ->
                DiscoveredDeviceRow(
                    device = dev,
                    onBrowseNow = { onOpenDiscoveredDevice(dev) },
                    onSaveWithCreds = {
                        editingServer = NetworkServer(
                            name = dev.name,
                            protocol = dev.protocol,
                            host = dev.host,
                            port = dev.port
                        )
                        showAddDialog = true
                    }
                )
            }
        }
    }

    if (showAddDialog) {
        AddEditServerDialog(
            initial = editingServer,
            onDismiss = { showAddDialog = false },
            onSave = { srv ->
                onSaveServer(srv)
                showAddDialog = false
            },
            onTest = onTestConnection
        )
    }

    if (showDirectUrlDialog) {
        DirectUrlDialog(
            onDismiss = { showDirectUrlDialog = false },
            onPlay = { url, title ->
                showDirectUrlDialog = false
                onPlayDirectUrl(url, title)
            }
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SavedServerRow(
    server: NetworkServer,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            onClick = onOpen,
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = AvpColors.Surface,
                focusedContainerColor = AvpColors.SurfaceFocused,
                contentColor = AvpColors.TextPrimary
            ),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(BorderStroke(2.dp, AvpColors.Primary))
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
                        .background(AvpColors.Primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Storage,
                        contentDescription = null,
                        tint = AvpColors.Primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = server.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = buildString {
                        append(server.protocol.name)
                        append("  •  ")
                        append(server.host)
                        if (server.shareName.isNotBlank()) append("/${server.shareName}")
                        if (server.username.isNotBlank()) append("  (${server.username})")
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AvpColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        SmallIconBtn(icon = Icons.Rounded.Edit, contentDescription = str(R.string.action_edit), onClick = onEdit)
        SmallIconBtn(
            icon = Icons.Rounded.Delete,
            contentDescription = str(R.string.action_delete),
            tint = AvpColors.Danger,
            onClick = onDelete
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DiscoveredDeviceRow(
    device: DiscoveredDevice,
    onBrowseNow: () -> Unit,
    onSaveWithCreds: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            onClick = onBrowseNow,
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = AvpColors.Surface,
                focusedContainerColor = AvpColors.SurfaceFocused,
                contentColor = AvpColors.TextPrimary
            ),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(BorderStroke(2.dp, AvpColors.Secondary))
            ),
            modifier = Modifier.weight(1f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Dns,
                    contentDescription = null,
                    tint = AvpColors.Secondary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = device.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${device.protocol.name}  •  ${device.host}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AvpColors.TextSecondary
                    )
                }
                Text(
                    text = str(R.string.action_browse),
                    style = MaterialTheme.typography.labelLarge,
                    color = AvpColors.Secondary
                )
            }
        }
        if (device.protocol != NetworkProtocol.UPNP) {
            SmallIconBtn(
                icon = Icons.Rounded.Edit,
                contentDescription = str(R.string.save_with_credentials),
                onClick = onSaveWithCreds
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ActionPill(
    icon: ImageVector,
    label: String,
    primary: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) AvpColors.Primary else AvpColors.SurfaceElevated,
            focusedContainerColor = if (primary) AvpColors.PrimaryGlow else AvpColors.Primary,
            contentColor = if (primary) Color(0xFF061124) else AvpColors.TextPrimary,
            focusedContentColor = Color.White
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text = label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SmallIconBtn(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = AvpColors.TextSecondary,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AvpColors.Surface,
            focusedContainerColor = AvpColors.Primary,
            contentColor = tint,
            focusedContentColor = Color.White
        ),
        modifier = Modifier.size(48.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(imageVector = icon, contentDescription = contentDescription, modifier = Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AddEditServerDialog(
    initial: NetworkServer?,
    onDismiss: () -> Unit,
    onSave: (NetworkServer) -> Unit,
    onTest: suspend (NetworkServer) -> Result<String>
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var protocol by remember { mutableStateOf(initial?.protocol ?: NetworkProtocol.SMB) }
    var host by remember { mutableStateOf(initial?.host ?: "") }
    var port by remember { mutableStateOf((initial?.port ?: protocol.defaultPort).toString()) }
    var shareName by remember { mutableStateOf(initial?.shareName ?: "") }
    var username by remember { mutableStateOf(initial?.username ?: "") }
    var password by remember { mutableStateOf(initial?.password ?: "") }
    var domain by remember { mutableStateOf(initial?.domain ?: "") }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var isTesting by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    fun buildCandidate(): NetworkServer {
        val parsedPort = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: protocol.defaultPort
        return NetworkServer(
            id = initial?.id ?: 0L,
            name = name.ifBlank { host.ifBlank { str(R.string.my_server) } },
            protocol = protocol,
            host = host.trim(),
            port = parsedPort,
            shareName = if (protocol == NetworkProtocol.SMB) shareName.trim() else "",
            username = username.trim(),
            password = password,
            domain = domain.trim()
        )
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(560.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (initial != null && initial.id != 0L) str(R.string.edit_network_server) else str(R.string.add_network_server),
                style = MaterialTheme.typography.headlineMedium,
                color = AvpColors.TextPrimary
            )

            // Protocol selector row
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(NetworkProtocol.SMB, NetworkProtocol.FTP, NetworkProtocol.SFTP, NetworkProtocol.WEBDAV).forEach { p ->
                    val selected = p == protocol
                    Surface(
                        onClick = {
                            protocol = p
                            port = p.defaultPort.toString()
                        },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (selected) AvpColors.Primary else AvpColors.Surface,
                            focusedContainerColor = AvpColors.PrimaryGlow,
                            contentColor = if (selected) Color(0xFF061124) else AvpColors.TextPrimary,
                            focusedContentColor = Color.White
                        )
                    ) {
                        Text(
                            text = p.name,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            val fieldColors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AvpColors.Primary,
                unfocusedBorderColor = AvpColors.Divider,
                focusedTextColor = AvpColors.TextPrimary,
                unfocusedTextColor = AvpColors.TextPrimary,
                focusedLabelColor = AvpColors.Primary,
                unfocusedLabelColor = AvpColors.TextSecondary,
                cursorColor = AvpColors.Primary
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(str(R.string.field_display_name)) },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text(str(R.string.field_host)) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.weight(2.2f)
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { ch -> ch.isDigit() }.take(5) },
                    label = { Text(str(R.string.field_port)) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.weight(0.8f)
                )
            }

            if (protocol == NetworkProtocol.SMB) {
                OutlinedTextField(
                    value = shareName,
                    onValueChange = { shareName = it },
                    label = { Text(str(R.string.field_share_name)) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(str(R.string.field_username)) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(str(R.string.password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = fieldColors,
                    modifier = Modifier.weight(1f)
                )
            }

            if (testStatus != null) {
                Text(
                    text = testStatus!!,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (testStatus!!.startsWith("OK")) AvpColors.Secondary else AvpColors.Danger
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ActionPill(
                    icon = Icons.Rounded.Radar,
                    label = if (isTesting) str(R.string.testing) else str(R.string.action_test),
                    onClick = {
                        if (host.isBlank() || isTesting) return@ActionPill
                        isTesting = true
                        testStatus = null
                        scope.launch {
                            val result = onTest(buildCandidate())
                            testStatus = result.fold(
                                onSuccess = { "OK: $it" },
                                onFailure = { str(R.string.error_prefixed, it.message ?: str(R.string.connection_failed)) }
                            )
                            isTesting = false
                        }
                    }
                )
                Spacer(Modifier.width(10.dp))
                ActionPill(icon = Icons.Rounded.Delete, label = str(R.string.action_cancel), onClick = onDismiss)
                Spacer(Modifier.width(10.dp))
                ActionPill(
                    icon = Icons.Rounded.Add,
                    label = str(R.string.action_save),
                    primary = true,
                    onClick = {
                        if (host.isNotBlank()) onSave(buildCandidate())
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DirectUrlDialog(
    onDismiss: () -> Unit,
    onPlay: (String, String) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(520.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(AvpColors.SurfaceElevated)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(str(R.string.play_direct_url), style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)
            val fieldColors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AvpColors.Primary,
                unfocusedBorderColor = AvpColors.Divider,
                focusedTextColor = AvpColors.TextPrimary,
                unfocusedTextColor = AvpColors.TextPrimary,
                cursorColor = AvpColors.Primary
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(str(R.string.field_url)) },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(str(R.string.field_title_optional)) },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ActionPill(icon = Icons.Rounded.Delete, label = str(R.string.action_cancel), onClick = onDismiss)
                Spacer(Modifier.width(10.dp))
                ActionPill(
                    icon = Icons.Rounded.Link,
                    label = str(R.string.play_now),
                    primary = true,
                    onClick = { if (url.isNotBlank()) onPlay(url, title) }
                )
            }
        }
    }
}
