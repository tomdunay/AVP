package com.avp.tv.ui.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.avp.tv.ExternalActivityGuard
import com.avp.tv.R
import com.avp.tv.i18n.str
import com.avp.tv.ui.components.AvpDialogActionRow
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.UUID

private object Artwork {
    val cache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    @Volatile private var hasArt: Boolean? = null
    fun changed() {
        hasArt = null
        revision++
    }
    val slots = Semaphore(2)
    var revision by mutableIntStateOf(0)
    fun file(context: Context, source: String) =
        AtomicFile(File(context.filesDir, "art/" + UUID.nameUUIDFromBytes(source.toByteArray()) + ".jpg"))

    fun load(context: Context, source: String): Bitmap? {
        if (hasArt == null) hasArt = File(context.filesDir, "art").list()?.isNotEmpty() == true
        if (hasArt == false) return null
        cache.get(source)?.let { return it }
        val art = file(context, source)
        if (!art.baseFile.isFile) return null
        return runCatching { art.openRead().use { BitmapFactory.decodeStream(it) } }
            .getOrNull()?.also { cache.put(source, it) }
    }

    fun save(context: Context, source: String, uri: android.net.Uri) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        fun decode() = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, options) }
        decode()
        require(options.outWidth > 0 && options.outHeight > 0)
        options.inJustDecodeBounds = false
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 512) {
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        }
        val bitmap = requireNotNull(decode())
        val file = file(context, source)
        file.baseFile.parentFile?.mkdirs()
        val stream = file.startWrite()
        try {
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, stream))
            file.finishWrite(stream)
        } catch (error: Throwable) {
            file.failWrite(stream)
            throw error
        }
        cache.put(source, bitmap)
    }
}

@Composable
internal fun CoverArt(source: String, modifier: Modifier) {
    val context = LocalContext.current
    var bitmap by remember(source) { mutableStateOf(Artwork.cache.get(source)) }
    LaunchedEffect(source, Artwork.revision) {
        bitmap = withContext(Dispatchers.IO) { Artwork.slots.withPermit { Artwork.load(context, source) } }
    }
    bitmap?.let { Image(it.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop) }
}

@Composable
internal fun ArtworkActions(source: String, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exists by remember(source) { mutableStateOf(false) }
    LaunchedEffect(source) { exists = withContext(Dispatchers.IO) { Artwork.file(context, source).baseFile.exists() } }
    fun failed() = Toast.makeText(context, str(R.string.art_error), Toast.LENGTH_SHORT).show()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        ExternalActivityGuard.end()
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) { Artwork.save(context, source, uri) }
                Artwork.changed()
                dismiss()
            } catch (e: CancellationException) { throw e } catch (_: Exception) { failed() }
        }
    }
    AvpDialogActionRow(Icons.Rounded.Image, str(R.string.cover_art)) {
        ExternalActivityGuard.begin()
        runCatching { picker.launch(arrayOf("image/*")) }
            .onFailure { ExternalActivityGuard.end(); failed() }
    }
    if (exists) AvpDialogActionRow(Icons.Rounded.Image, str(R.string.clear_art)) {
        scope.launch {
            withContext(Dispatchers.IO) {
                Artwork.file(context, source).delete()
                Artwork.cache.remove(source)
            }
            Artwork.changed()
            dismiss()
        }
    }
}
