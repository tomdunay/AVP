package com.avp.tv.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.avp.tv.AvpApplication
import com.avp.tv.ExternalActivityGuard
import com.avp.tv.R
import com.avp.tv.data.prefs.*
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.*
import kotlinx.coroutines.*

@Composable
internal fun SettingsTransfer(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<AppSettings?>(null) }
    fun failed() = Toast.makeText(context, str(R.string.transfer_failed), Toast.LENGTH_LONG).show()
    fun saved() = Toast.makeText(context, str(R.string.saved_name, str(R.string.settings_title)), Toast.LENGTH_SHORT).show()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        ExternalActivityGuard.end()
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use {
                        it.write(PortableSettings.encode(settings))
                    }
                }
                saved()
            } catch (e: CancellationException) { throw e } catch (_: Exception) { failed() }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        ExternalActivityGuard.end()
        if (uri != null) scope.launch {
            try {
                pending = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.bufferedReader().use { reader ->
                        val text = StringBuilder()
                        val block = CharArray(2048)
                        while (true) {
                            val size = reader.read(block)
                            if (size < 0) break
                            require(text.length + size <= 32768)
                            text.append(block, 0, size)
                        }
                        PortableSettings.decode(text.toString())
                    }
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { failed() }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AvpDialogButton(str(R.string.action_export)) {
            ExternalActivityGuard.begin()
            runCatching { export.launch("avp-settings.json") }
                .onFailure { ExternalActivityGuard.end(); failed() }
        }
        AvpDialogButton(str(R.string.action_import)) {
            ExternalActivityGuard.begin()
            runCatching { picker.launch(arrayOf("application/json", "text/plain")) }
                .onFailure { ExternalActivityGuard.end(); failed() }
        }
    }
    pending?.let { prefs ->
        AvpConfirmDialog(str(R.string.action_import), str(R.string.transfer_confirm), str(R.string.action_import),
            Icons.Rounded.Settings, onDismiss = { pending = null }, onConfirm = {
                pending = null
                scope.launch {
                    try {
                        (context.applicationContext as AvpApplication).settingsRepository.importPortableSettings(prefs)
                        saved()
                    } catch (e: CancellationException) { throw e } catch (_: Exception) { failed() }
                }
            })
    }
}
