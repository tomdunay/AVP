package com.avp.tv.ui.iptv

import android.util.AtomicFile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.avp.tv.R
import com.avp.tv.data.iptv.*
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.*
import com.avp.tv.ui.theme.AvpColors
import com.avp.tv.ui.theme.Surface
import kotlinx.coroutines.*
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
internal fun GuideDialog(
    groups: List<IptvCountryGroup>, hidden: Set<String>,
    play: (IptvChannel, List<IptvChannel>, Int) -> Unit, dismiss: () -> Unit
) {
    val context = LocalContext.current
    val file = remember { AtomicFile(File(context.filesDir, "guide.xml")) }
    var guide by remember { mutableStateOf(emptyMap<String, List<Programme>>()) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val clock = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            failed = false
            try {
                guide = withContext(Dispatchers.IO) {
                    val temp = File.createTempFile("guide", ".xml", context.cacheDir)
                    try {
                        temp.outputStream().use { output ->
                            context.contentResolver.openInputStream(uri)!!.use { input ->
                                val chunk = ByteArray(32768)
                                var bytes = 0
                                while (true) {
                                    ensureActive()
                                    val n = input.read(chunk)
                                    if (n < 0) break
                                    bytes += n
                                    require(bytes <= 64 * 1024 * 1024)
                                    output.write(chunk, 0, n)
                                }
                            }
                        }
                        // Validate before replacing the last imported guide.
                        val parsed = temp.inputStream().use { XmlTv.parse(it, now) }
                        require(parsed.isNotEmpty())
                        val output = file.startWrite()
                        try {
                            temp.inputStream().use { it.copyTo(output) }
                            file.finishWrite(output)
                        } catch (error: Throwable) {
                            file.failWrite(output)
                            throw error
                        }
                        parsed
                    } finally {
                        temp.delete()
                    }
                }
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }
    LaunchedEffect(Unit) {
        guide = withContext(Dispatchers.IO) {
            runCatching { file.openRead().use { XmlTv.parse(it, now) } }.getOrDefault(emptyMap())
                .also { if (file.baseFile.exists() && it.isEmpty()) failed = true }
        }
        busy = false
        while (true) { delay(60000); now = System.currentTimeMillis() }
    }
    val channels = remember(guide, groups, hidden, now) {
        groups.asSequence().flatMap { it.channels.asSequence() }.filter { ch ->
            ch.streamUrl !in hidden && guide[ch.guideId]?.any { it.end > now } == true
        }.distinctBy { it.streamUrl }.toList()
    }
    AvpContextDialog(str(R.string.tv_guide), width = 680.dp, onDismiss = dismiss) { focus ->
        AvpDialogActionRow(Icons.Rounded.Add, str(R.string.action_import) + " XMLTV (.xml)",
            modifier = Modifier.focusRequester(focus)) {
            if (!busy) runCatching { picker.launch(arrayOf("*/*")) }.onFailure { failed = true }
        }
        if (busy) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
        if (failed || (!busy && channels.isEmpty())) Text(str(R.string.guide_hint), color = AvpColors.TextSecondary)
        LazyColumn(Modifier.weight(1f, false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(channels, key = { _, ch -> ch.streamUrl }) { i, ch ->
                Surface(onClick = { dismiss(); play(ch, channels, i) }) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(ch.name)
                        val schedule = guide[ch.guideId].orEmpty().filter { it.end > now }.take(3)
                        schedule.forEachIndexed { index, p ->
                            Text(clock.format(Date(p.start)) + "   " + p.title)
                            if (index == 0 && p.description.isNotBlank()) Text(p.description, maxLines = 2)
                        }
                    }
                }
            }
        }
    }
}
