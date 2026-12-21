package com.avp.tv.data.network

import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.avp.tv.data.model.DiscoveredDevice
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.videolan.libvlc.Dialog
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.MediaBrowser
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/** Releases MediaBrowsers off the main thread: release() blocks until VLC's discovery threads exit. */
private val browserReleaseExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
    Thread(r, "avp-vlc-browser-release").apply { isDaemon = true }
}

private const val TAG = "AVP_DISCOVERY"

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
                        Log.w(TAG, "VLC Dialog Error: ${dialog.title} - ${dialog.text}")
                    }

                    override fun onDisplay(dialog: Dialog.LoginDialog) {
                        val creds = activeCreds
                        if (creds != null && creds.first.isNotBlank()) {
                            if (!credsAttemptedForCurrentBrowse) {
                                credsAttemptedForCurrentBrowse = true
                                Log.d(TAG, "VLC LoginDialog: posting saved credentials for '${creds.first}'")
                                dialog.postLogin(creds.first, creds.second, false)
                            } else {
                                authRejectedForCurrentBrowse = true
                                Log.w(TAG, "VLC LoginDialog: saved credentials rejected, dismissing")
                                dialog.dismiss()
                            }
                        } else if (!guestAttemptedForCurrentBrowse) {
                            guestAttemptedForCurrentBrowse = true
                            Log.d(TAG, "VLC LoginDialog: trying Guest login")
                            dialog.postLogin("Guest", "", false)
                        } else {
                            authRejectedForCurrentBrowse = true
                            Log.w(TAG, "VLC LoginDialog: guest rejected, dismissing")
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
                Uri.parse(targetUri).path.isNullOrEmpty()
            ) {
                "$targetUri/"
            } else {
                targetUri
            }

            val startMs = System.currentTimeMillis()
            Log.d(TAG, "MediaBrowser.browse URI: $normalizedUri")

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
                                Log.d(TAG, "MediaBrowser.onBrowseEnd: $count items in ${System.currentTimeMillis() - startMs}ms")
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
                                    Log.e(TAG, "MediaBrowser init failed: ${err.message}", err)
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
                                    browserToStart.browse(Uri.parse(normalizedUri), MediaBrowser.Flag.Interact)
                                }.onFailure { err ->
                                    browseError = err
                                    Log.e(TAG, "MediaBrowser.browse failed: ${err.message}", err)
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
                    val done = kotlinx.coroutines.CompletableDeferred<Unit>()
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
                    throw java.io.IOException("Authentication failed for ${server.host}")
                }
                lastDialogError?.let { throw java.io.IOException(it) }
                if (!completedNormally) {
                    throw java.io.IOException("Timed out connecting to ${server.host}")
                }
            }
            Log.d(TAG, "LibVlcBrowser returning ${snapshot.size} items in ${System.currentTimeMillis() - startMs}ms for $normalizedUri")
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

/**
 * Discovers SMB (NetBIOS/dsm, mDNS), UPnP/DLNA, and NFS servers on the local network
 * using VLC for Android's own MediaBrowser.discoverNetworkShares() + Android NSD + MulticastLock.
 */
class LanDiscoveryManager(
    private val context: Context,
    private val sharedLibVlc: () -> LibVLC
) {

    private val _devices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val devices: StateFlow<List<DiscoveredDevice>> = _devices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val discoveredMap = LinkedHashMap<String, DiscoveredDevice>()

    private var multicastLock: WifiManager.MulticastLock? = null
    private var nsdManager: NsdManager? = null
    private var nsdListener: NsdManager.DiscoveryListener? = null
    @Volatile
    private var mediaBrowser: MediaBrowser? = null
    private val discoveryGen = AtomicLong(0L)

    fun startDiscovery() {
        scope.launch {
            synchronized(this@LanDiscoveryManager) {
                stopDiscoveryInternal()
                val gen = discoveryGen.incrementAndGet()
                synchronized(discoveredMap) {
                    discoveredMap.clear()
                    _devices.value = emptyList()
                }
                _isScanning.value = true

                acquireMulticastLock()
                startLibVlcMediaBrowserDiscovery(gen)
                startNsdDiscovery(gen)
                // Discovery can stay "running" indefinitely; end the visible scanning state
                // after a bounded window while keeping any devices already found.
                scope.launch {
                    delay(12_000)
                    if (discoveryGen.get() == gen) {
                        _isScanning.value = false
                    }
                }
            }
        }
    }

    private fun acquireMulticastLock() {
        runCatching {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifi?.createMulticastLock("avp_lan_discovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.onFailure {
            Log.w(TAG, "Could not acquire MulticastLock: ${it.message}")
        }
    }

    private fun startNsdDiscovery(gen: Long) {
        runCatching {
            val manager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
                ?: return
            nsdManager = manager
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(service: NsdServiceInfo) {
                    if (discoveryGen.get() != gen) return
                    runCatching {
                        @Suppress("DEPRECATION")
                        manager.resolveService(service, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                                if (discoveryGen.get() != gen) return
                                @Suppress("DEPRECATION")
                                val hostAddr = serviceInfo.host?.hostAddress ?: return
                                val port = if (serviceInfo.port > 0) serviceInfo.port else 445
                                val portPart = if (port != 445) ":$port" else ""
                                addDevice(
                                    DiscoveredDevice(
                                        name = serviceInfo.serviceName.ifBlank { hostAddr },
                                        host = hostAddr,
                                        port = port,
                                        protocol = NetworkProtocol.SMB,
                                        uri = "smb://$hostAddr$portPart/"
                                    )
                                )
                            }
                        })
                    }
                }

                override fun onServiceLost(service: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }
            nsdListener = listener
            manager.discoverServices("_smb._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    private fun startLibVlcMediaBrowserDiscovery(gen: Long) {
        runCatching {
            val vlc = sharedLibVlc()
            Log.d(TAG, "Starting MediaBrowser.discoverNetworkShares()")

            val listener = object : MediaBrowser.EventListener {
                override fun onMediaAdded(index: Int, media: IMedia) {
                    if (discoveryGen.get() == gen) {
                        handleDiscoveredMedia(media)
                    }
                }

                override fun onMediaRemoved(index: Int, media: IMedia) {}

                override fun onBrowseEnd() {
                    Log.d(TAG, "MediaBrowser.discoverNetworkShares() onBrowseEnd")
                }
            }

            mainHandler.post {
                val mbToRelease = synchronized(this@LanDiscoveryManager) {
                    if (discoveryGen.get() != gen) return@post
                    try {
                        val mb = MediaBrowser(vlc, listener, mainHandler)
                        if (discoveryGen.get() != gen) {
                            mb
                        } else {
                            mediaBrowser = mb
                            mb.discoverNetworkShares()
                            null
                        }
                    } catch (e: Throwable) {
                        Log.e(TAG, "MediaBrowser.discoverNetworkShares() failed", e)
                        null
                    }
                }
                if (mbToRelease != null) {
                    browserReleaseExecutor.execute { runCatching { mbToRelease.release() } }
                }
            }
        }.onFailure {
            Log.e(TAG, "LibVLC discovery init failed", it)
        }
    }

    private fun handleDiscoveredMedia(media: IMedia) {
        val uri = media.uri?.toString() ?: return
        val parsedUri = Uri.parse(uri)
        val title = media.getMeta(IMedia.Meta.Title)?.takeIf { it.isNotBlank() }
            ?: parsedUri.host
            ?: uri
        val protocol = when {
            uri.startsWith("upnp://", ignoreCase = true) -> NetworkProtocol.UPNP
            uri.startsWith("ftp://", ignoreCase = true) -> NetworkProtocol.FTP
            uri.startsWith("sftp://", ignoreCase = true) -> NetworkProtocol.SFTP
            uri.startsWith("http://", ignoreCase = true) || uri.startsWith("https://", ignoreCase = true) -> NetworkProtocol.HTTP
            else -> NetworkProtocol.SMB
        }
        val parsedHost = parsedUri.host ?: title
        val parsedPort = if (parsedUri.port > 0) parsedUri.port else protocol.defaultPort
        Log.d(TAG, "Discovered LAN share: title='$title' uri='$uri' protocol=$protocol")
        addDevice(
            DiscoveredDevice(
                name = title,
                host = parsedHost,
                port = parsedPort,
                protocol = protocol,
                uri = uri
            )
        )
    }

    private fun addDevice(device: DiscoveredDevice) {
        synchronized(discoveredMap) {
            val key = "${device.protocol.name}:${device.uri.lowercase().trimEnd('/')}"
            if (discoveredMap[key] == device) return
            discoveredMap[key] = device
            _devices.value = discoveredMap.values.sortedWith { a, b ->
                FileFormatUtils.naturalCompare(a.name, b.name)
            }
        }
    }

    fun stopDiscovery() {
        scope.launch {
            stopDiscoveryInternal()
        }
    }

    @Synchronized
    private fun stopDiscoveryInternal() {
        discoveryGen.incrementAndGet()
        _isScanning.value = false
        nsdListener?.let { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        nsdListener = null
        val oldMb = mediaBrowser
        mediaBrowser = null
        if (oldMb != null) {
            // release() waits for UPnP/SMB discovery threads to stop (seconds): never on the main
            // thread, or leaving the Network tab freezes the app (ANR seen on the tablet).
            browserReleaseExecutor.execute { runCatching { oldMb.release() } }
        }
        multicastLock?.let { lock ->
            runCatching { if (lock.isHeld) lock.release() }
        }
        multicastLock = null
    }
}
