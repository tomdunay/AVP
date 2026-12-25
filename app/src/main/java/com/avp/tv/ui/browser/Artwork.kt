package com.avp.tv.ui.browser

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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

/** Replaces the file in one step, so a failed save leaves the previous picture in place. */
private fun AtomicFile.writeJpeg(bitmap: Bitmap, quality: Int) {
    val stream = startWrite()
    try {
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream))
        finishWrite(stream)
    } catch (error: Throwable) {
        failWrite(stream)
        throw error
    }
}

/** Pictures taken from videos while they play, for tiles with no chosen cover. */
internal object VideoFrames {
    private const val MAX_FILES = 60
    private fun folder(context: Context) = File(context.filesDir, "frames")
    private fun file(context: Context, source: String) =
        AtomicFile(File(folder(context), UUID.nameUUIDFromBytes(source.toByteArray()).toString() + ".jpg"))

    /** Mostly black frames (fades, credits) make useless pictures. */
    fun isUseful(bitmap: Bitmap): Boolean {
        var total = 0
        for (x in 1..15) for (y in 1..8) {
            val c = bitmap.getPixel(bitmap.width * x / 16, bitmap.height * y / 9)
            total += maxOf(c shr 16 and 255, c shr 8 and 255, c and 255)
        }
        return total / 120 >= 28
    }

    fun save(context: Context, source: String, bitmap: Bitmap) {
        val target = file(context, source)
        folder(context).mkdirs()
        target.writeJpeg(bitmap, 85)
        folder(context).listFiles()?.sortedByDescending { it.lastModified() }?.drop(MAX_FILES)?.forEach { it.delete() }
    }

    fun load(context: Context, source: String): Bitmap? {
        val saved = file(context, source)
        if (!saved.baseFile.isFile) return null
        // Two bytes per dot: photos look the same and take half the memory.
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        return runCatching { saved.openRead().use { BitmapFactory.decodeStream(it, null, options) } }.getOrNull()
    }

    fun delete(context: Context, source: String) = file(context, source).delete()
    fun clear(context: Context) { folder(context).deleteRecursively() }
}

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

    fun save(context: Context, source: String, uri: Uri) {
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
        file.writeJpeg(bitmap, 88)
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

/** The chosen cover for [source], or else a frame saved while it played. */
@Composable
internal fun rememberVideoPicture(source: String): Bitmap? {
    val context = LocalContext.current
    var bitmap by remember(source) { mutableStateOf(Artwork.cache.get(source)) }
    LaunchedEffect(source, Artwork.revision) {
        bitmap = withContext(Dispatchers.IO) {
            Artwork.slots.withPermit { Artwork.load(context, source) ?: VideoFrames.load(context, source) }
        }
    }
    return bitmap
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

/** The video's picture, darkened towards the bottom so text stays readable over it. */
@Composable
internal fun TilePicture(source: String, modifier: Modifier) {
    val picture = rememberVideoPicture(source) ?: return
    Image(remember(picture) { picture.asImageBitmap() }, null, modifier.drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(listOf(Color(0x80000000), Color(0xD9000000))))
    }, contentScale = ContentScale.Crop)
}
