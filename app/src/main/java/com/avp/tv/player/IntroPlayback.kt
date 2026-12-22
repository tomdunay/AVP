package com.avp.tv.player

import android.content.Context
import android.media.audiofx.Visualizer
import android.util.Base64
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import com.avp.tv.data.prefs.AppSettings
import com.avp.tv.ui.PlaybackSession
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.nio.ByteBuffer
import java.util.UUID

internal class IntroPlayback(private val context: Context, val key: String?) {
    private val prefs by lazy { context.getSharedPreferences("intro_marks", Context.MODE_PRIVATE) }
    var pending by mutableStateOf<Long?>(null)
    var manual by mutableStateOf<Intro?>(null)
        private set
    var chapter by mutableStateOf<Intro?>(null)
    var learned by mutableStateOf<Intro?>(null)
    var dismissed by mutableStateOf(false)
    var hasSong by mutableStateOf(false)
    var revision by mutableIntStateOf(0)
        private set

    fun restore() {
        if (key == null) return
        val end = prefs.getLong("$key.end", -1)
        if (end > 0) manual = Intro(prefs.getLong("$key.start", 0), end)
        hasSong = prefs.contains("$key.song") || prefs.contains("$key.sample")
    }

    fun markEnd(end: Long) {
        val start = pending ?: return
        if (key == null || end - start !in 2000..240000) return
        prefs.edit { putLong("$key.start", start).putLong("$key.end", end) }
        manual = Intro(start, end)
        pending = null
        dismissed = false
    }

    fun forget() {
        if (key == null) return
        prefs.edit {
            for (name in listOf("start", "end", "sample", "episode", "song")) remove("$key.$name")
        }
        manual = null
        learned = null
        pending = null
        hasSong = false
        revision++
    }

    private fun read(name: String): IntArray? {
        val encoded = prefs.getString(name, null) ?: return null
        return runCatching {
            val buffer = ByteBuffer.wrap(Base64.decode(encoded, Base64.NO_WRAP)).asIntBuffer()
            require(buffer.remaining() in 24..IntroMatch.FRAMES)
            IntArray(buffer.remaining()).also { buffer.get(it) }
        }.getOrNull()
    }

    private fun encode(data: IntArray): String {
        val bytes = ByteBuffer.allocate(data.size * 4)
        bytes.asIntBuffer().put(data)
        return Base64.encodeToString(bytes.array(), Base64.NO_WRAP)
    }

    suspend fun listen(controller: VlcPlayerController, uri: String) {
        val sessionId = controller.introSessionId ?: return
        if (key == null || sessionId <= 0 || controller.currentPositionMs() >= 240000) return
        val theme = read("$key.song")
        val episode = UUID.nameUUIDFromBytes(uri.toByteArray()).toString()
        if (theme == null && episode == prefs.getString("$key.episode", null)) return
        val frames = IntArray(IntroMatch.FRAMES)
        val hit = withContext(Dispatchers.Default) {
            sampleSession(sessionId, controller, uri, frames, theme)
        }
        if (hit != null) {
            learned = hit
        } else if (theme == null && frames.count { it != 0 } >= frames.size * 3 / 4) {
            val previous = read("$key.sample")
            val match = if (previous == null) null else withContext(Dispatchers.Default) {
                IntroMatch.learn(previous, frames)
            }
            if (match != null) {
                prefs.edit { putString("$key.song", encode(match)).remove("$key.sample").remove("$key.episode") }
            } else {
                prefs.edit { putString("$key.sample", encode(frames)).putString("$key.episode", episode) }
            }
            hasSong = true
        }
    }
}

// Poll only the dedicated VLC output, never the device mix or a microphone.
// Some TVs do not provide the effect. Playback must continue unchanged on those devices.
internal suspend fun sampleSession(
    sessionId: Int, controller: VlcPlayerController, uri: String, frames: IntArray, theme: IntArray?
): Intro? {
    if (sessionId <= 0) return null
    var effect: Visualizer? = null
    try {
        val source = Visualizer(sessionId)
        effect = source
        if (source.setCaptureSize(512) != Visualizer.SUCCESS ||
            source.setEnabled(true) != Visualizer.SUCCESS) return null
        val fft = ByteArray(512)
        val spectrum = IntroSpectrum()
        var index = -1
        while (true) {
            delay(90)
            val state = controller.uiState.value
            if (state.activeMediaUri != uri || state.hasEnded || state.errorMessage != null) return null
            val next = (controller.currentPositionMs() / 500).toInt()
            if (next !in frames.indices) return null
            if (!state.isPlaying || state.isBuffering || state.playbackRate != 1f) continue
            if (next != index && index >= 0) {
                frames[index] = spectrum.finish()
                if (theme != null) IntroMatch.recognize(theme, frames, index + 1)?.let { return it }
            }
            index = next
            if (source.getFft(fft) != Visualizer.SUCCESS) return null
            spectrum.add(fft)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: RuntimeException) {
        return null
    } catch (_: LinkageError) {
        return null
    } finally {
        runCatching { effect?.release() }
    }
}

@Composable
internal fun rememberIntro(
    session: PlaybackSession, controller: VlcPlayerController, settings: AppSettings, state: PlayerUiState,
    enabled: Boolean
): IntroPlayback? {
    if (!enabled || !settings.skipIntro) return null
    val context = LocalContext.current.applicationContext
    val uri = session.currentItem.fullUri
    val intro = remember(uri, session.parentPath) {
        IntroPlayback(context, seasonKey(uri, session.currentItem.name, session.parentPath))
    }
    val ready = state.activeMediaUri == uri && state.durationMs > 60000 && state.isPlaying
    LaunchedEffect(intro) { intro.restore() }
    LaunchedEffect(intro, ready) {
        if (ready && intro.manual == null && intro.chapter == null) {
            controller.samplePlayback { intro.chapter = chapterIntro(it.chapters) }
        }
    }
    val listen = ready && settings.learnIntros && !settings.audioPassthrough &&
        intro.manual == null && intro.chapter == null && intro.learned == null && intro.pending == null
    LaunchedEffect(intro, listen, intro.revision) {
        if (listen) {
            delay(350)
            intro.listen(controller, uri)
        }
    }
    return intro
}

@Composable
internal fun introButtonTarget(
    intro: IntroPlayback?, controller: VlcPlayerController, duration: Long, learn: Boolean
): Long? {
    if (intro == null || intro.dismissed || intro.pending != null) return null
    val span = intro.manual ?: intro.chapter ?: intro.learned?.takeIf { learn } ?: return null
    return key(span, duration) {
        val active by remember {
            controller.positionMs.map { span.available(it, duration) }.distinctUntilChanged()
        }.collectAsState(initial = false)
        if (active) span.end else null
    }
}
