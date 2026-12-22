package com.avp.tv.data.network

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.net.toUri
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.videolan.libvlc.Dialog
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.MediaBrowser
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/** Releases MediaBrowsers off the main thread: release() blocks until VLC's discovery threads exit. */
internal val browserReleaseExecutor = Executors.newSingleThreadExecutor { r ->
    Thread(r, "avp-vlc-browser-release").apply { isDaemon = true }
}

internal const val DISCOVERY_TAG = "AVP_DISCOVERY"

/**
 * LibVLC MediaBrowser-backed network directory browser.
 * Uses the exact same MediaBrowser + Dialog.Callbacks mechanism as VLC for Android,
 * supporting SMB (v1/v2/v3, NetBIOS, guest & authenticated), UPnP/DLNA, FTP, SFTP, and HTTP.
 */
class LibVlcBrowser(private val context: Context) {

    @Volatile
    private var libVlc: LibVLC? = null

    @Volatile
    private var activeCreds: Pair<String, String>? = null

    @Volatile
    private var credsAttemptedForCurrentBrowse = false

    @Volatile
    private var guestAttemptedForCurrentBrowse = false

    @Volatile
    private var authRejectedForCurrentBrowse = false

    @Volatile
    private var lastDialogError: String? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val browseMutex = Mutex()

    /** Shared with [LanDiscoveryManager] so a LAN scan does not load a whole extra LibVLC. */
    fun getLibVlc(): LibVLC {
        return libVlc ?: synchronized(this) {
            libVlc ?: LibVLC(
                context.applicationContext,
                arrayListOf(
                    "--no-drop-late-frames",
                    "--no-skip-frames"
                )
            ).also { vlc ->
                Dialog.setCallbacks(vlc, object : Dialog.Callbacks {
                    override fun onDisplay(dialog: Dialog.ErrorMessage) {
                        val msg = listOfNotNull(dialog.title?.takeIf { it.isNotBlank() }, dialog.text?.takeIf { it.isNotBlank() })
                            .joinToString(": ")
                        if (msg.isNotBlank()) lastDialogError = msg
                        Log.w(DISCOVERY_TAG, "VLC Dialog Error: ${dialog.title} - ${dialog.text}")
                    }

                    override fun onDisplay(dialog: Dialog.LoginDialog) {
                        val creds = activeCreds
                        if (creds != null && creds.first.isNotBlank()) {
                            if (!credsAttemptedForCurrentBrowse) {
                                credsAttemptedForCurrentBrowse = true
                                Log.d(DISCOVERY_TAG, "VLC LoginDialog: posting saved credentials for '${creds.first}'")
                                dialog.postLogin(creds.first, creds.second, false)
                            } else {
                                authRejectedForCurrentBrowse = true
                                Log.w(DISCOVERY_TAG, "VLC LoginDialog: saved credentials rejected, dismissing")
                                dialog.dismiss()
                            }
                        } else if (!guestAttemptedForCurrentBrowse) {
                            guestAttemptedForCurrentBrowse = true
                            Log.d(DISCOVERY_TAG, "VLC LoginDialog: trying Guest login")
                            dialog.postLogin("Guest", "", false)
                        } else {
                            authRejectedForCurrentBrowse = true
                            Log.w(DISCOVERY_TAG, "VLC LoginDialog: guest rejected, dismissing")
                            dialog.dismiss()
                        }
                    }

                    override fun onDisplay(dialog: Dialog.QuestionDialog) {
                        // Auto-accept host key / certificate prompts
                        dialog.postAction(1)
                    }

                    override fun onDisplay(dialog: Dialog.ProgressDialog) {}
                    override fun onCanceled(dialog: Dialog) {}
                    override fun onProgressUpdate(dialog: Dialog.ProgressDialog) {}
                })
                libVlc = vlc
            }
        }
    }

    suspend fun listUri(
        server: NetworkServer,
        relativePath: String,
        targetUri: String,
        throwOnFailure: Boolean = false,
        timeoutMs: Long = 9_000L
    ): List<NetworkFileItem> = browseMutex.withLock {
        withContext(Dispatchers.IO) {
            val vlc = getLibVlc()
            activeCreds = if (server.username.isNotBlank()) {
                server.username to server.password
            } else {
                null
            }
            credsAttemptedForCurrentBrowse = false
            guestAttemptedForCurrentBrowse = false
            authRejectedForCurrentBrowse = false
            lastDialogError = null

            val normalizedUri = if (server.protocol == NetworkProtocol.SMB &&
                !targetUri.endsWith("/") &&
                targetUri.toUri().path.isNullOrEmpty()
            ) {
                "$targetUri/"
            } else {
                targetUri
            }

            val startMs = System.currentTimeMillis()
            Log.d(DISCOVERY_TAG, "MediaBrowser.browse URI: $normalizedUri")

            val collected = ArrayList<NetworkFileItem>()
            val seenUris = HashSet<String>()
            val collectLock = Any()
            val browserLock = Any()
            val finished = AtomicBoolean(false)
            val activeBrowser = AtomicReference<MediaBrowser?>(null)
            var browseError: Throwable? = null
            var completedNormally = false

            try {
                val res = withTimeoutOrNull(timeoutMs) {
                    suspendCancellableCoroutine<Unit> { cont ->
                        val listener = object : MediaBrowser.EventListener {
                            override fun onMediaAdded(index: Int, media: IMedia) {
                                if (finished.get()) return
                                val childUri = media.uri?.toString() ?: return
                                if (!seenUris.add(childUri)) return

                                val rawTitle = media.getMeta(IMedia.Meta.Title)?.takeIf { it.isNotBlank() }
                                    ?: media.uri?.lastPathSegment
                                    ?: return
                                val decodedName = runCatching {
                                    URLDecoder.decode(rawTitle.replace("+", "%2B"), "UTF-8")
                                }
                                    .getOrDefault(rawTitle)
                                    .trim('/')
                                if (decodedName.isBlank() || decodedName == "." || decodedName == "..") return

                                val isDir = media.type == IMedia.Type.Directory ||
                                    media.type == IMedia.Type.Playlist ||
                                    childUri.endsWith("/") ||
                                    (server.protocol == NetworkProtocol.UPNP && !FileFormatUtils.isVideoFile(decodedName) && !childUri.contains("http://"))

                                val childPath = if (relativePath.isBlank()) {
                                    decodedName
                                } else {
                                    "${relativePath.trimEnd('/')}/$decodedName"
                                }

                                synchronized(collectLock) {
                                    if (!finished.get()) {
                                        collected.add(
                                            NetworkFileItem(
                                                id = "${server.id}:$childUri",
                                                name = decodedName,
                                                path = childPath,
                                                fullUri = childUri,
                                                isDirectory = isDir,
                                                sizeBytes = 0L,
                                                lastModifiedMs = 0L,
                                                protocol = server.protocol,
                                                serverId = server.id
                                            )
                                        )
                                    }
                                }
                            }

                            override fun onMediaRemoved(index: Int, media: IMedia) {}

                            override fun onBrowseEnd() {
                                val count = synchronized(collectLock) { collected.size }
                                Log.d(DISCOVERY_TAG, "MediaBrowser.onBrowseEnd: $count items in ${System.currentTimeMillis() - startMs}ms")
                                if (cont.isActive) cont.resume(Unit)
                            }
                        }

                        mainHandler.post {
                            val browserToStart = synchronized(browserLock) {
                                if (finished.get() || !cont.isActive) return@post
                                try {
                                    MediaBrowser(vlc, listener, mainHandler).also { activeBrowser.set(it) }
                                } catch (err: Throwable) {
                                    browseError = err
                                    Log.e(DISCOVERY_TAG, "MediaBrowser init failed: ${err.message}", err)
                                    if (cont.isActive) cont.resume(Unit)
                                    return@post
                                }
                            }
                            // Run browse() under browserLock so finally cannot release() concurrently
                            synchronized(browserLock) {
                                if (finished.get() || activeBrowser.get() !== browserToStart) {
                                    return@post
                                }
                                runCatching {
                                    browserToStart.browse(normalizedUri.toUri(), MediaBrowser.Flag.Interact)
                                }.onFailure { err ->
                                    browseError = err
                                    Log.e(DISCOVERY_TAG, "MediaBrowser.browse failed: ${err.message}", err)
                                    if (cont.isActive) cont.resume(Unit)
                                }
                            }
                        }
                    }
                }
                completedNormally = res != null
            } finally {
                // Always clear credentials so subsequent discovery/browses never leak them
                activeCreds = null
                // Always release MediaBrowser BEFORE releasing browseMutex, so the next folder browse never
                // races with teardown. Off the main thread: release() joins VLC's discovery threads.
                val browserToRelease = synchronized(browserLock) {
                    finished.set(true)
                    activeBrowser.getAndSet(null)
                }
                if (browserToRelease != null) {
                    val done = CompletableDeferred<Unit>()
                    browserReleaseExecutor.execute {
                        runCatching { browserToRelease.release() }
                        done.complete(Unit)
                    }
                    withTimeoutOrNull(1500L) { done.await() }
                }
            }

            val snapshot = synchronized(collectLock) { ArrayList(collected) }
            if (throwOnFailure && (snapshot.isEmpty() || !completedNormally || browseError != null)) {
                browseError?.let { throw it }
                if (authRejectedForCurrentBrowse) {
                    throw IOException("Authentication failed for ${server.host}")
                }
                lastDialogError?.let { throw IOException(it) }
                if (!completedNormally) {
                    throw IOException("Timed out connecting to ${server.host}")
                }
            }
            Log.d(DISCOVERY_TAG, "LibVlcBrowser returning ${snapshot.size} items in ${System.currentTimeMillis() - startMs}ms for $normalizedUri")
            snapshot
        }
    }

    fun release() {
        synchronized(this) {
            libVlc?.let { vlc ->
                runCatching { Dialog.setCallbacks(vlc, null) }
                runCatching { vlc.release() }
            }
            libVlc = null
        }
    }
}
