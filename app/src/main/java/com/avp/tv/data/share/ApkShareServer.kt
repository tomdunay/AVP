package com.avp.tv.data.share

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger

private const val SHARE_TAG = "AVP_SHARE"

object ShareSupport {
    /**
     * Share AVP is only offered on phones and tablets (touchscreen, no TV/leanback interface),
     * and needs Android 8+ for the ADB client's crypto.
     */
    fun isAvailable(context: Context): Boolean {
        val pm = context.packageManager
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) &&
            !pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    /** The APK this device is running, or null if it was installed as split APKs (cannot be shared as one file). */
    fun installedApk(context: Context): File? {
        val info = context.applicationInfo
        if (!info.splitSourceDirs.isNullOrEmpty()) return null
        return File(info.sourceDir).takeIf { it.canRead() }
    }

    /** This device's IPv4 address and prefix length on a local Wi-Fi or Ethernet (non-VPN) network. */
    fun localIpv4(context: Context): Pair<Inet4Address, Int>? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        val active = cm.activeNetwork
        @Suppress("DEPRECATION")
        val candidates = buildList {
            if (active != null) add(active)
            cm.allNetworks.forEach { if (it != active) add(it) }
        }
        for (net in candidates) {
            val caps = cm.getNetworkCapabilities(net) ?: continue
            val isLan = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            if (!isLan || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val props = cm.getLinkProperties(net) ?: continue
            val link = props.linkAddresses.firstOrNull {
                val a = it.address
                a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress
            } ?: continue
            return (link.address as Inet4Address) to link.prefixLength
        }
        return null
    }
}

/**
 * Minimal HTTP server that hands out this device's own APK to any browser (or the Downloader app)
 * on the local network. Any GET path returns the APK, so typing just "192.168.1.x:8765" works.
 * Runs only while the Share AVP screen is open.
 */
class ApkShareServer(private val apk: File) {

    private val lock = Any()
    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var shutDown = false
    private val activeClients = ConcurrentHashMap.newKeySet<Socket>()
    private val workers = Executors.newFixedThreadPool(8) { r ->
        Thread(r, "avp-share-http").apply { isDaemon = true }
    }
    private val downloads = AtomicInteger(0)

    @Volatile
    var onDownloadStarted: ((clientAddress: String) -> Unit)? = null

    /** Starts listening on the first free port from [preferredPort] upward; returns the port. */
    @Throws(IOException::class)
    fun start(bindAddress: InetAddress, preferredPort: Int = DEFAULT_PORT): Int {
        stop()
        var lastError: IOException? = null
        for (port in preferredPort until preferredPort + 10) {
            val socket = try {
                ServerSocket(port, 16, bindAddress)
            } catch (e: IOException) {
                lastError = e
                continue
            }
            val started = synchronized(lock) {
                if (shutDown) {
                    runCatching { socket.close() }
                    throw IOException("Server shut down")
                }
                serverSocket = socket
                try {
                    workers.execute { acceptLoop(socket) }
                    true
                } catch (e: RejectedExecutionException) {
                    serverSocket = null
                    runCatching { socket.close() }
                    throw IOException("Server shut down", e)
                }
            }
            if (started) return port
        }
        throw lastError ?: IOException("No free port")
    }

    fun stop() {
        val toClose = synchronized(lock) {
            val s = serverSocket
            serverSocket = null
            s
        }
        runCatching { toClose?.close() }
        activeClients.forEach { runCatching { it.close() } }
        activeClients.clear()
    }

    fun shutdown() {
        synchronized(lock) { shutDown = true }
        stop()
        workers.shutdownNow()
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed && !shutDown) {
            val client = try {
                socket.accept()
            } catch (_: SocketException) {
                break
            } catch (e: IOException) {
                Log.w(SHARE_TAG, "accept failed: ${e.message}")
                continue
            }
            try {
                workers.execute { handle(client) }
            } catch (_: RejectedExecutionException) {
                runCatching { client.close() }
                break
            }
        }
    }

    private fun handle(client: Socket) {
        activeClients.add(client)
        try {
            client.use { sock ->
                runCatching {
                    sock.soTimeout = 15_000
                    val reader = sock.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    val requestLine = reader.readLine() ?: return
                    // Drain headers (bounded to prevent malformed-client DoS)
                    var headerCount = 0
                    while (headerCount < 64) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        headerCount++
                    }
                    val method = requestLine.substringBefore(' ').uppercase()
                    val path = requestLine.substringAfter(' ').substringBefore(' ')
                    val out = sock.getOutputStream()

                    if (path.startsWith("/favicon")) {
                        out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        out.flush()
                        return
                    }
                    if (method != "GET" && method != "HEAD") {
                        out.write("HTTP/1.1 405 Method Not Allowed\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        out.flush()
                        return
                    }

                    val length = apk.length()
                    val headers = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: application/vnd.android.package-archive\r\n")
                        append("Content-Disposition: attachment; filename=\"AVP.apk\"\r\n")
                        append("Content-Length: $length\r\n")
                        append("Accept-Ranges: none\r\n")
                        append("Cache-Control: no-store\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    out.write(headers.toByteArray(Charsets.ISO_8859_1))
                    if (method == "GET") {
                        downloads.incrementAndGet()
                        onDownloadStarted?.invoke(sock.inetAddress.hostAddress ?: "")
                        apk.inputStream().use { it.copyTo(out, 256 * 1024) }
                    }
                    out.flush()
                }.onFailure {
                    Log.w(SHARE_TAG, "Request from ${sock.inetAddress.hostAddress} failed: ${it.message}")
                }
            }
        } finally {
            activeClients.remove(client)
        }
    }

    companion object {
        const val DEFAULT_PORT = 8765
    }
}
