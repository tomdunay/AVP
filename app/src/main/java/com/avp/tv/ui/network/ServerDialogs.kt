package com.avp.tv.ui.network

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpDialogContainer
import com.avp.tv.ui.components.AvpTextField
import com.avp.tv.ui.components.AvpTextPill
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface
import kotlinx.coroutines.launch

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun AddEditServerDialog(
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
    // Guests need neither a name nor a password. Only SMB servers know them.
    var guest by remember { mutableStateOf(initial?.username.isNullOrBlank()) }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var testOk by remember { mutableStateOf(false) }
    var hostError by remember { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    fun buildCandidate(): NetworkServer {
        val asGuest = guest && protocol == NetworkProtocol.SMB
        val parsedPort = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: protocol.defaultPort
        return NetworkServer(
            id = initial?.id ?: 0L,
            name = name.ifBlank { host.ifBlank { str(R.string.my_server) } },
            protocol = protocol,
            host = host.trim(),
            port = parsedPort,
            shareName = if (protocol == NetworkProtocol.SMB) shareName.trim() else "",
            username = if (asGuest) "" else username.trim(),
            password = if (asGuest) "" else password,
            domain = initial?.domain?.trim() ?: ""
        )
    }

    AvpDialogContainer(
        width = 560.dp,
        verticalSpacing = 12.dp,
        modifier = Modifier.verticalScroll(rememberScrollState()),
        onDismiss = onDismiss
    ) {
        Text(
            text = if (initial != null && initial.id != 0L) str(R.string.edit_network_server) else str(R.string.add_network_server),
            style = MaterialTheme.typography.headlineMedium,
            color = AvpColors.TextPrimary
        )

        // Protocol selector row. The selected one is blue, so the highlighted one must not be.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(NetworkProtocol.SMB, NetworkProtocol.FTP, NetworkProtocol.SFTP, NetworkProtocol.WEBDAV).forEach { p ->
                val selected = p == protocol
                Surface(
                    onClick = {
                        protocol = p
                        port = p.defaultPort.toString()
                        testStatus = null
                        hostError = false
                    },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (selected) AvpColors.Primary else AvpColors.Surface,
                        focusedContainerColor = Color.White,
                        contentColor = if (selected) AvpColors.OnAccent else AvpColors.TextPrimary,
                        focusedContentColor = AvpColors.OnAccent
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

        AvpTextField(name, { name = it; testStatus = null }, str(R.string.field_display_name))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AvpTextField(host, { host = it; testStatus = null; hostError = false }, str(R.string.field_host), modifier = Modifier.weight(2.2f))
            AvpTextField(port, { port = it.filter { ch -> ch.isDigit() }.take(5); testStatus = null }, str(R.string.field_port), modifier = Modifier.weight(0.8f))
        }
        if (hostError) {
            Text(
                text = str(R.string.host_required),
                style = MaterialTheme.typography.bodyMedium,
                color = AvpColors.Danger
            )
        }

        if (protocol == NetworkProtocol.SMB) {
            AvpTextPill(
                icon = if (guest) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                label = str(R.string.guest_access),
                onClick = { guest = !guest; testStatus = null }
            )
        }

        if (!guest || protocol != NetworkProtocol.SMB) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AvpTextField(username, { username = it; testStatus = null }, str(R.string.field_username), modifier = Modifier.weight(1f))
            AvpTextField(password, { password = it; testStatus = null }, str(R.string.password), password = true, modifier = Modifier.weight(1f))
        }

        if (protocol == NetworkProtocol.SMB) {
            AvpTextField(shareName, { shareName = it; testStatus = null }, str(R.string.field_share_name))
        }

        if (testStatus != null) {
            Text(
                text = testStatus!!,
                style = MaterialTheme.typography.bodyMedium,
                color = if (testOk) AvpColors.Secondary else AvpColors.Danger
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvpTextPill(
                icon = Icons.Rounded.Radar,
                label = if (isTesting) str(R.string.testing) else str(R.string.action_test),
                onClick = {
                    if (isTesting) return@AvpTextPill
                    if (host.isBlank()) {
                        hostError = true
                        return@AvpTextPill
                    }
                    hostError = false
                    isTesting = true
                    testStatus = null
                    scope.launch {
                        val result = onTest(buildCandidate())
                        testOk = result.isSuccess
                        testStatus = result.fold(
                            onSuccess = { str(R.string.test_connected, it) },
                            onFailure = { str(R.string.error_prefixed, it.message ?: str(R.string.connection_failed)) }
                        )
                        isTesting = false
                    }
                }
            )
            Spacer(Modifier.width(10.dp))
            AvpTextPill(icon = Icons.Rounded.Close, label = str(R.string.action_cancel), onClick = onDismiss)
            Spacer(Modifier.width(10.dp))
            AvpTextPill(
                icon = Icons.Rounded.Add,
                label = str(R.string.action_save),
                primary = true,
                onClick = {
                    if (host.isBlank()) {
                        hostError = true
                    } else {
                        hostError = false
                        onSave(buildCandidate())
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun DirectUrlDialog(
    onDismiss: () -> Unit,
    onPlay: (String, String) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }

    AvpDialogContainer(width = 520.dp, verticalSpacing = 12.dp, onDismiss = onDismiss) {
        Text(str(R.string.play_direct_url), style = MaterialTheme.typography.headlineMedium, color = AvpColors.TextPrimary)
        AvpTextField(url, { url = it }, str(R.string.field_url))
        AvpTextField(title, { title = it }, str(R.string.field_title_optional))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            AvpTextPill(icon = Icons.Rounded.Delete, label = str(R.string.action_cancel), onClick = onDismiss)
            Spacer(Modifier.width(10.dp))
            AvpTextPill(
                icon = Icons.Rounded.Link,
                label = str(R.string.play_now),
                primary = true,
                onClick = { if (url.isNotBlank()) onPlay(url, title) }
            )
        }
    }
}
