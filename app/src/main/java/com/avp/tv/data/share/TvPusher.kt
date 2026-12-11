package com.avp.tv.data.share

import com.avp.tv.i18n.str
import com.avp.tv.R
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import dadb.AdbKeyPair
import dadb.Dadb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import okio.source
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/** A device on the local network with ADB-over-network listening (Fire TV, Android TV, etc.). */
data class AdbTarget(val host: String, val port: Int = ADB_PORT)

const val ADB_PORT = 5555

/**
 * Finds Android TVs on the Wi-Fi with network ADB enabled and pushes this device's APK onto them,
 * the same way `adb install -r` from a computer would. The TV asks once to allow this phone/tablet.
 */
class TvPusher(context: Context) {

    private val appContext = context.applicationContext
    private val keyDir = File(appContext.filesDir, "adb_keys")

    /** Thrown when the target TV connected over ADB, but cannot install this ARM APK. */
    class IncompatibleTargetException(message: String) : IOException(message)

    sealed interface Stage {
        data object Connecting : Stage
        data class Installing(val model: String, val sentBytes: Long, val totalBytes: Long) : Stage
    }

    /** Scans this device's /24 subnet for hosts with port 5555 open. */
    suspend fun scan(): List<AdbTarget> = withContext(Dispatchers.IO) {
        val (own, prefix) = ShareSupport.localIpv4(appContext) ?: throw IOException(str(R.string.not_on_wifi))
        val bytes = own.address
        // Never scan more than the local /24, even on larger networks
        val effectivePrefix = maxOf(prefix, 24)
        val hostCount = (1 shl (32 - effectivePrefix)) - 2
        if (hostCount <= 0) return@withContext emptyList()
        val base = ((bytes[0].toInt() and 0xFF) shl 24) or ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
        val network = base and (-1 shl (32 - effectivePrefix))
        val ownHost = own.hostAddress

        val semaphore = Semaphore(32)
        coroutineScope {
            (1..hostCount).map { offset ->
                async {
                    val ip = network + offset
                    val host = "${(ip ushr 24) and 0xFF}.${(ip ushr 16) and 0xFF}.${(ip ushr 8) and 0xFF}.${ip and 0xFF}"
                    if (host == ownHost) return@async null
                    semaphore.withPermit {
                        if (isPortOpen(host, ADB_PORT, 400)) AdbTarget(host) else null
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    /**
     * Connects to [target] (the TV shows an "Allow USB debugging?" prompt the first time),
     * then installs [apk] as an update, keeping the app's data. Returns the TV's model name.
     */
    suspend fun install(target: AdbTarget, apk: File, onStage: (Stage) -> Unit): String =
        withContext(Dispatchers.IO) {
            onStage(Stage.Connecting)
            val activeDadb = AtomicReference<Dadb?>(null)
            val cancelled = AtomicBoolean(false)
            val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    cancelled.set(true)
                    runCatching { activeDadb.getAndSet(null)?.close() }
                }
            }
            try {
                withFullSpeedWifi { installLocked(target, apk, onStage, activeDadb, cancelled) }
            } finally {
                cancelHandle?.dispose()
            }
        }

    private fun installLocked(
        target: AdbTarget,
        apk: File,
        onStage: (Stage) -> Unit,
        activeDadb: AtomicReference<Dadb?>,
        cancelled: AtomicBoolean
    ): String {
        // Generous read timeout: the first connection waits for someone to press Allow on the TV,
        // and installing a ~100 MB APK on a TV stick can take a while.
        val dadb = Dadb.create(target.host, target.port, keyPair(), CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS)
        activeDadb.set(dadb)
        if (cancelled.get()) {
            runCatching { dadb.close() }
            throw CancellationException("Install cancelled")
        }
        val result = dadb.use { conn ->
            try {
                val model = conn.shell("getprop ro.product.model").output.trim().ifBlank { target.host }
                val abis = conn.shell("getprop ro.product.cpu.abilist").output
                if (!abis.contains("armeabi-v7a") && !abis.contains("arm64-v8a")) {
                    throw IncompatibleTargetException(str(R.string.not_arm_device, model, abis.trim()))
                }

                val total = apk.length()
                var sent = 0L
                var lastReported = -1L
                onStage(Stage.Installing(model, 0L, total))
                val counting = object : ForwardingSource(apk.source()) {
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        if (cancelled.get()) throw CancellationException("Install cancelled")
                        val n = super.read(sink, byteCount)
                        if (n > 0) {
                            sent += n
                            // Report roughly every 1%
                            if (sent - lastReported >= total / 100 || sent == total) {
                                lastReported = sent
                                onStage(Stage.Installing(model, sent, total))
                            }
                        }
                        return n
                    }
                }
                try {
                    counting.buffer().use { source ->
                        if (!flowControlledInstall(conn, source, total, cancelled)) {
                            // Reflection unavailable: fall back to dadb's own (unthrottled) installer
                            conn.install(source, total, "-r")
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    if (cancelled.get()) throw CancellationException("Install cancelled")
                    throw IOException(friendlyInstallError(e.message.orEmpty()), e)
                }
                // A sideloaded app is not precompiled (Play Store installs are): until Android gets to it,
                // the UI runs interpreted and D-pad navigation stutters on TV hardware. Compile it now.
                // Best effort: the app is installed either way.
                if (!cancelled.get()) {
                    runCatching { conn.shell("cmd package compile -m speed -f $PACKAGE_NAME") }
                }
                model
            } finally {
                activeDadb.compareAndSet(conn, null)
            }
        }
        return result
    }

    /**
     * The Fire TV's older ADB needs one packet acknowledged before the next (about 400 round trips
     * for the APK), so Wi-Fi power saving on this phone/tablet slows the push down badly.
     * Hold a low-latency Wi-Fi lock for the duration.
     */
    private inline fun <T> withFullSpeedWifi(block: () -> T): T {
        val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        val lock = runCatching { wifi?.createWifiLock(mode, "AVP:share")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
        try {
            return block()
        } finally {
            runCatching { lock?.release() }
        }
    }

    /**
     * Streams the APK into `cmd package install -S` in packets of at most [MAX_CHUNK] bytes and
     * waits for the TV's OKAY after each one, as the ADB protocol requires. dadb's own installer
     * sends 1 MB packets back to back without waiting, which older adbd builds (Fire OS 7 /
     * Android 9 Fire Sticks) can't keep up with: the connection drops with "broken pipe".
     * Returns false if dadb's internals couldn't be reached, so the caller can fall back.
     */
    private fun flowControlledInstall(
        dadb: Dadb,
        source: BufferedSource,
        total: Long,
        cancelled: AtomicBoolean
    ): Boolean {
        val handles = cachedDadbHandles ?: return false
        val streamClass = handles.streamClass
        val nextMessage = handles.nextMessage
        val maxPayloadField = handles.maxPayloadField
        val writerField = handles.writerField
        val localIdField = handles.localIdField
        val remoteIdField = handles.remoteIdField
        val writeWrite = handles.writeWrite

        dadb.open("exec:cmd package install -S $total -r").use { stream ->
            if (!streamClass.isInstance(stream)) return false
            val writer = writerField.get(stream)
            val localId = localIdField.getInt(stream)
            val remoteId = remoteIdField.getInt(stream)
            val chunk = minOf(MAX_CHUNK, maxPayloadField.getInt(stream))
            val buf = ByteArray(chunk)
            var remaining = total
            while (remaining > 0) {
                if (cancelled.get()) throw CancellationException("Install cancelled")
                // Fill the whole packet first: a BufferedSource read returns at most 8 KB, and
                // sending 8 KB packets means ~13,000 acknowledged round trips instead of ~400.
                val n = minOf(chunk.toLong(), remaining).toInt()
                var filled = 0
                while (filled < n) {
                    val r = source.read(buf, filled, n - filled)
                    if (r <= 0) throw IOException("APK ended early")
                    filled += r
                }
                // The array must be exactly the packet's size: the writer checksums all of it
                val packet = if (n == buf.size) buf else buf.copyOf(n)
                try {
                    writeWrite.invoke(writer, localId, remoteId, packet, 0, n)
                    nextMessage.invoke(stream, CMD_OKAY)
                } catch (e: java.lang.reflect.InvocationTargetException) {
                    throw (e.targetException as? IOException) ?: IOException(e.targetException.message, e.targetException)
                }
                remaining -= n
            }
            val result = stream.source.readUtf8().trim()
            if (!result.startsWith("Success")) throw IOException(result)
        }
        return true
    }

    private fun keyPair(): AdbKeyPair {
        val priv = File(keyDir, "adbkey")
        val pub = File(keyDir, "adbkey.pub")
        if (!priv.exists() || !pub.exists()) {
            keyDir.mkdirs()
            AdbKeyPair.generate(priv, pub)
        }
        return AdbKeyPair.read(priv, pub)
    }

    companion object {
        private class DadbReflectionHandles(
            val streamClass: Class<*>,
            val nextMessage: java.lang.reflect.Method,
            val maxPayloadField: java.lang.reflect.Field,
            val writerField: java.lang.reflect.Field,
            val localIdField: java.lang.reflect.Field,
            val remoteIdField: java.lang.reflect.Field,
            val writeWrite: java.lang.reflect.Method
        )

        private val cachedDadbHandles: DadbReflectionHandles? by lazy {
            runCatching {
                val sc = Class.forName("dadb.AdbStreamImpl")
                val int = Int::class.javaPrimitiveType
                DadbReflectionHandles(
                    streamClass = sc,
                    nextMessage = sc.getDeclaredMethod("nextMessage", int).apply { isAccessible = true },
                    maxPayloadField = sc.getDeclaredField("maxPayloadSize").apply { isAccessible = true },
                    writerField = sc.getDeclaredField("adbWriter").apply { isAccessible = true },
                    localIdField = sc.getDeclaredField("localId").apply { isAccessible = true },
                    remoteIdField = sc.getDeclaredField("remoteId").apply { isAccessible = true },
                    writeWrite = Class.forName("dadb.AdbWriter")
                        .getDeclaredMethod("writeWrite", int, int, ByteArray::class.java, int, int)
                        .apply { isAccessible = true }
                )
            }.getOrNull()
        }

        private const val PACKAGE_NAME = "com.avp.tv"
        private const val CONNECT_TIMEOUT_MS = 4_000
        private const val READ_TIMEOUT_MS = 120_000
        /** 256 KB packets: tested reliable and fast on a Fire OS 7 stick, which drops 1 MB ones. */
        private const val MAX_CHUNK = 256 * 1024
        /** ADB "OKAY" command word. */
        private const val CMD_OKAY = 0x59414b4f

        fun isPortOpen(host: String, port: Int, timeoutMs: Int): Boolean = runCatching {
            Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
            true
        }.getOrDefault(false)

        fun friendlyInstallError(raw: String): String = when {
            "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in raw ->
                str(R.string.push_err_signature)
            "INSTALL_FAILED_VERSION_DOWNGRADE" in raw ->
                str(R.string.push_err_downgrade)
            "INSTALL_FAILED_INSUFFICIENT_STORAGE" in raw ->
                str(R.string.push_err_storage)
            "INSTALL_FAILED_NO_MATCHING_ABIS" in raw ->
                str(R.string.push_err_abi)
            raw.isBlank() -> str(R.string.install_failed_dot)
            else -> str(R.string.install_failed_detail, raw.trim().take(200))
        }
    }
}
